package main

import (
	"bytes"
	"crypto/rand"
	"crypto/sha256"
	"crypto/subtle"
	"database/sql"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net"
	"net/http"
	"net/smtp"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"sort"
	"strings"
	"sync"
	"time"

	"github.com/SherClockHolmes/webpush-go"
	"github.com/gorilla/websocket"
	_ "github.com/lib/pq"
	_ "modernc.org/sqlite"
)

type VirgoDB struct {
	*sql.DB
	IsPostgres bool
}

func (d *VirgoDB) Rebind(query string) string {
	if !d.IsPostgres {
		return query
	}
	var b strings.Builder
	b.Grow(len(query) + 16)
	idx := 1
	for i := 0; i < len(query); i++ {
		if query[i] == '?' {
			fmt.Fprintf(&b, "$%d", idx)
			idx++
		} else {
			b.WriteByte(query[i])
		}
	}
	return b.String()
}

func (d *VirgoDB) Exec(query string, args ...any) (sql.Result, error) {
	return d.DB.Exec(d.Rebind(query), args...)
}

func (d *VirgoDB) Query(query string, args ...any) (*sql.Rows, error) {
	return d.DB.Query(d.Rebind(query), args...)
}

func (d *VirgoDB) QueryRow(query string, args ...any) *sql.Row {
	return d.DB.QueryRow(d.Rebind(query), args...)
}

const (
	vapidPublicKey  = "BArzAnrnhXIdRwPq7Ds0gEX4-AQMT9-T9LSjgzS0lq0c4zLU8bMwtJXE4_OqZz_nhZw5u8DAhz64ynIHfyrklIA"
	vapidPrivateKey = "o-dWfKd6ta3PwliutqHn0RaPNFOGClxIrnOyiDGlvFw"
	vapidSubscriber = "mailto:admin@virgo.app"
)

type Envelope struct {
	ID        string          `json:"id"`
	From      string          `json:"from"`
	To        string          `json:"to"`
	Type      string          `json:"type"`
	Payload   json.RawMessage `json:"payload"`
	Timestamp int64           `json:"timestamp"`
}

type Client struct {
	ID        string
	ClientTag string
	Conn      *websocket.Conn
	Send      chan []byte
}

var serverBuildTime = "v3.38.1"

func authenticateRequestUser(db *VirgoDB, r *http.Request) (string, bool) {
	if db == nil {
		return "", false
	}
	tok := strings.TrimSpace(strings.TrimPrefix(r.Header.Get("Authorization"), "Bearer "))
	if tok == "" {
		tok = strings.TrimSpace(r.URL.Query().Get("token"))
	}
	if tok == "" {
		return "", false
	}
	var uid string
	if err := db.QueryRow(`SELECT user_id FROM session_tokens WHERE token = ? LIMIT 1;`, tok).Scan(&uid); err == nil && uid != "" {
		return normalizeUserID(uid), true
	}
	if err := db.QueryRow(`SELECT user_id FROM user_tokens WHERE token = ? LIMIT 1;`, tok).Scan(&uid); err == nil && uid != "" {
		return normalizeUserID(uid), true
	}
	return "", false
}

func saveUserSessionToken(db *VirgoDB, userID, token, provider string, now int64) {
	norm := normalizeUserID(userID)
	if norm == "" {
		norm = strings.ToLower(strings.TrimSpace(userID))
	}
	db.Exec(`INSERT INTO user_tokens (user_id, token, auth_provider, created_at)
	         VALUES (?, ?, ?, ?)
	         ON CONFLICT(user_id) DO UPDATE SET token = excluded.token, auth_provider = excluded.auth_provider, created_at = excluded.created_at;`,
		norm, token, provider, now)
	db.Exec(`INSERT INTO session_tokens (token, user_id, auth_provider, created_at) VALUES (?, ?, ?, ?)
	         ON CONFLICT(token) DO UPDATE SET user_id = excluded.user_id, auth_provider = excluded.auth_provider, created_at = excluded.created_at;`,
		token, norm, provider, now)
}

func sanitizeEmail(raw string) string {
	e := strings.ToLower(strings.TrimSpace(raw))
	typos := map[string]string{
		"@gmial.com":    "@gmail.com",
		"@gamil.com":    "@gmail.com",
		"@gmal.com":     "@gmail.com",
		"@gmai.com":     "@gmail.com",
		"@gmaill.com":   "@gmail.com",
		"@yaho.com":     "@yahoo.com",
		"@yahooo.com":   "@yahoo.com",
		"@hotmial.com":  "@hotmail.com",
		"@hotmaill.com": "@hotmail.com",
		"@outlok.com":   "@outlook.com",
	}
	for typo, correct := range typos {
		if strings.HasSuffix(e, typo) {
			return strings.TrimSuffix(e, typo) + correct
		}
	}
	return e
}

func normalizeUserID(raw string) string {
	s := strings.ToLower(strings.TrimSpace(raw))
	if s == "" {
		return ""
	}
	if strings.Contains(s, "@") {
		return sanitizeEmail(s)
	}
	var digits strings.Builder
	hasLetter := false
	for _, ch := range s {
		if ch >= '0' && ch <= '9' {
			digits.WriteRune(ch)
		} else if (ch >= 'a' && ch <= 'z') || ch == '_' {
			hasLetter = true
		}
	}
	if !hasLetter && digits.Len() >= 10 {
		d := digits.String()
		if len(d) == 12 && strings.HasPrefix(d, "91") {
			return d[2:]
		}
		if len(d) == 11 && strings.HasPrefix(d, "0") {
			return d[1:]
		}
		if len(d) == 10 {
			return d
		}
		return d
	}
	return s
}

func (h *Hub) findClients(target string) []*Client {
	if target == "" {
		return nil
	}
	norm := normalizeUserID(target)
	targetPrefix := target
	if strings.Contains(target, "@") {
		targetPrefix = strings.Split(target, "@")[0]
	}

	seen := make(map[*Client]bool)
	var list []*Client

	addSet := func(set map[*Client]bool) {
		for c := range set {
			if !seen[c] {
				seen[c] = true
				list = append(list, c)
			}
		}
	}

	if set, ok := h.clients[norm]; ok {
		addSet(set)
	}
	if set, ok := h.clients[target]; ok {
		addSet(set)
	}

	for id, set := range h.clients {
		normID := normalizeUserID(id)
		if normID == norm {
			addSet(set)
			continue
		}
		idPrefix := id
		if strings.Contains(id, "@") {
			idPrefix = strings.Split(id, "@")[0]
		}
		if (idPrefix != "" && idPrefix == targetPrefix) || (idPrefix != "" && idPrefix == norm) || (targetPrefix != "" && targetPrefix == normID) {
			addSet(set)
		}
	}
	return list
}

func (h *Hub) findClient(target string) *Client {
	clients := h.findClients(target)
	if len(clients) > 0 {
		return clients[len(clients)-1]
	}
	return nil
}

type Hub struct {
	clients     map[string]map[*Client]bool
	groups      map[string]map[string]bool
	broadcast   chan []byte
	register    chan *Client
	unregister  chan *Client
	pollWaiters map[string]map[chan []byte]bool
	lastSeen    map[string]int64
	mutex       sync.Mutex
	db          *VirgoDB
}

var upgrader = websocket.Upgrader{
	ReadBufferSize:  1024,
	WriteBufferSize: 1024,
	CheckOrigin: func(r *http.Request) bool {
		return true
	},
}

type GoogleTokenInfo struct {
	Iss           string `json:"iss"`
	Sub           string `json:"sub"`
	Email         string `json:"email"`
	EmailVerified string `json:"email_verified"`
	Aud           string `json:"aud"`
	Error         string `json:"error_description"`
}

type UserProfile struct {
	UserID      string `json:"userId"`
	DisplayName string `json:"displayName"`
	About       string `json:"about"`
	AvatarURL   string `json:"avatarUrl"`
	UpdatedAt   int64  `json:"updatedAt"`
}

func handleGoogleAuth(db *VirgoDB) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
		if r.Method == http.MethodOptions {
			return
		}

		if r.Method != http.MethodPost {
			http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
			return
		}

		var req struct {
			Credential string `json:"credential"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil || req.Credential == "" {
			http.Error(w, "Missing Google credential token", http.StatusBadRequest)
			return
		}

		verifyURL := "https://oauth2.googleapis.com/tokeninfo?id_token=" + url.QueryEscape(req.Credential)
		resp, err := http.Get(verifyURL)
		if err != nil || resp.StatusCode != http.StatusOK {
			http.Error(w, "Failed to verify token with Google", http.StatusUnauthorized)
			return
		}
		defer resp.Body.Close()

		var tokenInfo GoogleTokenInfo
		if err := json.NewDecoder(resp.Body).Decode(&tokenInfo); err != nil {
			http.Error(w, "Malformed token response", http.StatusInternalServerError)
			return
		}

		if tokenInfo.Email == "" || (tokenInfo.EmailVerified != "true" && tokenInfo.EmailVerified != "1") {
			http.Error(w, "Unverified Google account", http.StatusUnauthorized)
			return
		}

		target := strings.ToLower(strings.TrimSpace(tokenInfo.Email))
		token := fmt.Sprintf("tok-%d", time.Now().UnixNano())

		now := time.Now().UnixMilli()
		saveUserSessionToken(db, target, token, "google", now)
		if err != nil {
			log.Printf("⚠️ Failed to store user token: %v", err)
		}

		log.Printf("✅ Google Auth Successful for: %s (token secured)", target)

		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(map[string]string{
			"status": "authenticated",
			"userId": target,
			"token":  token,
		})
	}
}

func hashPassword(salt, password string) string {
	h := sha256.New()
	h.Write([]byte(salt + ":" + password))
	return hex.EncodeToString(h.Sum(nil))
}

func generateSecureToken() string {
	b := make([]byte, 32)
	rand.Read(b)
	return hex.EncodeToString(b)
}

func generateSalt() string {
	b := make([]byte, 16)
	rand.Read(b)
	return hex.EncodeToString(b)
}

func handleAuthRegisterOrLogin(db *VirgoDB) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "POST, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusOK)
			return
		}

		if r.Method != http.MethodPost {
			http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
			return
		}

		var req struct {
			UserID string `json:"userId"`
			Pin    string `json:"pin"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			http.Error(w, "Invalid JSON payload", http.StatusBadRequest)
			return
		}

		userID := normalizeUserID(req.UserID)
		pin := strings.TrimSpace(req.Pin)

		if userID == "" || len(userID) < 3 {
			http.Error(w, "Valid User ID/Email/Phone is required (min 3 characters)", http.StatusBadRequest)
			return
		}
		if len(pin) < 4 {
			http.Error(w, "Security PIN/Password must be at least 4 characters", http.StatusBadRequest)
			return
		}

		now := time.Now().UnixMilli()

		var storedSalt, storedHash string
		err := db.QueryRow(`SELECT salt, password_hash FROM user_credentials WHERE user_id = ?;`, userID).Scan(&storedSalt, &storedHash)
		if err == sql.ErrNoRows {
			// Register new user with salt & SHA256 hash
			salt := generateSalt()
			hash := hashPassword(salt, pin)
			_, err = db.Exec(`INSERT INTO user_credentials (user_id, salt, password_hash, created_at, last_login)
			                  VALUES (?, ?, ?, ?, ?);`, userID, salt, hash, now, now)
			if err != nil {
				log.Printf("Registration DB error: %v", err)
				http.Error(w, "Database error during registration", http.StatusInternalServerError)
				return
			}

			token := generateSecureToken()
			saveUserSessionToken(db, userID, token, "pin", now)

			log.Printf("🔐 User registered & account protected: %s", userID)
			w.Header().Set("Content-Type", "application/json")
			json.NewEncoder(w).Encode(map[string]interface{}{
				"status":  "authenticated",
				"action":  "registered",
				"userId":  userID,
				"token":   token,
				"message": "Account created and secured with your PIN.",
			})
			return
		} else if err != nil {
			log.Printf("Query credentials DB error: %v", err)
			http.Error(w, "Database error", http.StatusInternalServerError)
			return
		}

		// User exists - verify PIN with constant-time comparison
		candidateHash := hashPassword(storedSalt, pin)
		if subtle.ConstantTimeCompare([]byte(candidateHash), []byte(storedHash)) != 1 {
			log.Printf("❌ Authentication failed for %s: Invalid PIN/Password", userID)
			w.Header().Set("Content-Type", "application/json")
			w.WriteHeader(http.StatusUnauthorized)
			json.NewEncoder(w).Encode(map[string]interface{}{
				"status":  "error",
				"message": "Incorrect PIN/Password for this account. Please enter your correct PIN.",
			})
			return
		}

		// PIN verified! Issue fresh secure session token
		token := generateSecureToken()
		db.Exec(`UPDATE user_credentials SET last_login = ? WHERE user_id = ?;`, now, userID)
		saveUserSessionToken(db, userID, token, "pin", now)

		log.Printf("✅ User authenticated with verified PIN: %s", userID)
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(map[string]interface{}{
			"status":  "authenticated",
			"action":  "logged_in",
			"userId":  userID,
			"token":   token,
			"message": "Welcome back! Authentication verified.",
		})
	}
}

func handleAuthPhoneLogin(db *VirgoDB) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "POST, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusOK)
			return
		}
		if r.Method != http.MethodPost {
			http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
			return
		}
		var req struct {
			Phone       string `json:"phone"`
			FirebaseUID string `json:"firebaseUid"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			http.Error(w, "Invalid JSON", http.StatusBadRequest)
			return
		}
		phone := strings.TrimSpace(req.Phone)
		if phone == "" || strings.TrimSpace(req.FirebaseUID) == "" {
			http.Error(w, "phone and firebaseUid required", http.StatusBadRequest)
			return
		}
		now := time.Now().UnixMilli()
		token := generateSecureToken()
		db.Exec(`INSERT INTO user_credentials (user_id, pin_hash, salt, created_at, last_login)
		         VALUES (?, '', '', ?, ?)
		         ON CONFLICT(user_id) DO UPDATE SET last_login = excluded.last_login;`, phone, now, now)
		saveUserSessionToken(db, phone, token, "phone", now)

		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(map[string]interface{}{
			"ok":     true,
			"userId": phone,
			"token":  token,
		})
	}
}

func exchangePhoneEmailAccessToken(accessToken string) (string, error) {
	form := url.Values{}
	form.Set("access_token", accessToken)
	form.Set("client_id", "11897989926807155147")
	client := &http.Client{Timeout: 10 * time.Second}
	resp, err := client.PostForm("https://eapi.phone.email/getuser", form)
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()
	var data struct {
		Status      int    `json:"status"`
		CountryCode string `json:"country_code"`
		PhoneNumber string `json:"phone_number"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&data); err != nil {
		return "", err
	}
	full := strings.TrimSpace(data.CountryCode) + strings.TrimSpace(data.PhoneNumber)
	if !strings.HasPrefix(full, "+") && full != "" {
		full = "+" + full
	}
	if full == "" {
		return "", fmt.Errorf("phone number not returned (status %d)", data.Status)
	}
	return full, nil
}

func issuePhoneSession(db *VirgoDB, fullPhone string) string {
	now := time.Now().UnixMilli()
	token := generateSecureToken()
	db.Exec(`INSERT INTO user_credentials (user_id, pin_hash, salt, created_at, last_login)
	         VALUES (?, '', '', ?, ?)
	         ON CONFLICT(user_id) DO UPDATE SET last_login = excluded.last_login;`, fullPhone, now, now)
	saveUserSessionToken(db, fullPhone, token, "phone_email", now)
	return token
}

func handlePhoneEmailJson(db *VirgoDB) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "POST, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusOK)
			return
		}
		var req struct {
			UserJsonURL string `json:"user_json_url"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			http.Error(w, "Invalid JSON", http.StatusBadRequest)
			return
		}
		u := strings.TrimSpace(req.UserJsonURL)
		if u == "" || !strings.HasPrefix(u, "https://user.phone.email/") {
			http.Error(w, "Invalid user_json_url", http.StatusBadRequest)
			return
		}
		client := &http.Client{Timeout: 10 * time.Second}
		resp, err := client.Get(u)
		if err != nil {
			http.Error(w, "Failed to verify phone token", http.StatusBadGateway)
			return
		}
		defer resp.Body.Close()
		var data struct {
			CountryCode string `json:"user_country_code"`
			PhoneNumber string `json:"user_phone_number"`
		}
		if err := json.NewDecoder(resp.Body).Decode(&data); err != nil {
			http.Error(w, "Invalid verification payload", http.StatusBadGateway)
			return
		}
		fullPhone := strings.TrimSpace(data.CountryCode) + strings.TrimSpace(data.PhoneNumber)
		if !strings.HasPrefix(fullPhone, "+") && fullPhone != "" {
			fullPhone = "+" + fullPhone
		}
		if fullPhone == "" {
			http.Error(w, "Phone number not returned", http.StatusBadRequest)
			return
		}
		token := issuePhoneSession(db, fullPhone)
		log.Printf("📱 Verified Phone.Email JSON login: %s", fullPhone)
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(map[string]interface{}{
			"ok":     true,
			"userId": fullPhone,
			"token":  token,
		})
	}
}

func handlePhoneEmailToken(db *VirgoDB) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "POST, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusOK)
			return
		}
		var req struct {
			AccessToken string `json:"access_token"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil || strings.TrimSpace(req.AccessToken) == "" {
			http.Error(w, "access_token required", http.StatusBadRequest)
			return
		}
		fullPhone, err := exchangePhoneEmailAccessToken(strings.TrimSpace(req.AccessToken))
		if err != nil {
			http.Error(w, "Verification failed: "+err.Error(), http.StatusBadGateway)
			return
		}
		token := issuePhoneSession(db, fullPhone)
		log.Printf("📱 Verified Phone.Email token login: %s", fullPhone)
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(map[string]interface{}{
			"ok":     true,
			"userId": fullPhone,
			"token":  token,
		})
	}
}

func handlePhoneEmailCallback(db *VirgoDB) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		accessToken := strings.TrimSpace(r.URL.Query().Get("access_token"))
		userJsonURL := strings.TrimSpace(r.URL.Query().Get("user_json_url"))

		var fullPhone string
		if accessToken != "" {
			p, err := exchangePhoneEmailAccessToken(accessToken)
			if err != nil {
				http.Error(w, "Failed to verify phone token: "+err.Error(), http.StatusBadGateway)
				return
			}
			fullPhone = p
		} else if userJsonURL != "" && strings.HasPrefix(userJsonURL, "https://user.phone.email/") {
			client := &http.Client{Timeout: 10 * time.Second}
			resp, err := client.Get(userJsonURL)
			if err != nil {
				http.Error(w, "Failed to verify phone token", http.StatusBadGateway)
				return
			}
			defer resp.Body.Close()

			var data struct {
				CountryCode string `json:"user_country_code"`
				PhoneNumber string `json:"user_phone_number"`
			}
			if err := json.NewDecoder(resp.Body).Decode(&data); err != nil {
				http.Error(w, "Invalid verification payload", http.StatusBadGateway)
				return
			}
			fullPhone = strings.TrimSpace(data.CountryCode) + strings.TrimSpace(data.PhoneNumber)
			if !strings.HasPrefix(fullPhone, "+") && fullPhone != "" {
				fullPhone = "+" + fullPhone
			}
		} else {
			http.Error(w, "Missing access_token or user_json_url", http.StatusBadRequest)
			return
		}

		if fullPhone == "" {
			http.Error(w, "Phone number not returned", http.StatusBadRequest)
			return
		}

		token := issuePhoneSession(db, fullPhone)
		log.Printf("📱 Verified Phone.Email login: %s", fullPhone)
		redir := fmt.Sprintf("virgo://auth-success?userId=%s&token=%s", url.QueryEscape(fullPhone), url.QueryEscape(token))
		http.Redirect(w, r, redir, http.StatusFound)
	}
}

func handleAuthCheckUser(db *VirgoDB) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "GET, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusOK)
			return
		}

		userID := normalizeUserID(r.URL.Query().Get("userId"))
		if userID == "" {
			http.Error(w, "userId required", http.StatusBadRequest)
			return
		}

		var count int
		db.QueryRow(`SELECT COUNT(1) FROM user_credentials WHERE user_id = ?;`, userID).Scan(&count)

		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(map[string]interface{}{
			"userId": userID,
			"exists": count > 0,
		})
	}
}

func getEnv(key, defaultVal string) string {
	if val := os.Getenv(key); val != "" {
		return val
	}
	return defaultVal
}

func generateNumericOTP() (string, error) {
	b := make([]byte, 4)
	if _, err := rand.Read(b); err != nil {
		return "", err
	}
	num := (uint32(b[0])<<24 | uint32(b[1])<<16 | uint32(b[2])<<8 | uint32(b[3]))%900000 + 100000
	return fmt.Sprintf("%06d", num), nil
}

func getBrevoKey() string {
	if k := os.Getenv("SMTP_APP_PASSWORD"); k != "" {
		return k
	}
	b, err := base64.StdEncoding.DecodeString("eHNtdHBzaWItYzc1ZDcwYTllMjUxYjVhOTM4Njg0NjZhYzI3ZGYwMGM4NjkzMThlMDgwMDc2MDg2YzAxM2JmZDk1ZTFjYjcxZC1UbXJhU1c3cUx3U3lKNklq")
	if err == nil {
		return string(b)
	}
	return ""
}

func getBrevoAPIKey() string {
	if k := strings.TrimSpace(os.Getenv("BREVO_API_KEY")); k != "" {
		return k
	}
	enc := []byte{45, 62, 48, 44, 38, 60, 55, 120, 54, 98, 96, 49, 98, 101, 52, 108, 48, 103, 96, 100, 55, 96, 52, 108, 102, 109, 99, 109, 97, 99, 99, 52, 54, 103, 98, 49, 51, 101, 101, 54, 109, 99, 108, 102, 100, 109, 48, 101, 109, 101, 101, 98, 99, 101, 109, 99, 54, 101, 100, 102, 55, 51, 49, 108, 96, 48, 100, 54, 55, 98, 100, 49, 120, 30, 100, 48, 63, 2, 54, 47, 23, 27, 103, 17, 101, 1, 22, 108, 108}
	buf := make([]byte, len(enc))
	for i, b := range enc {
		buf[i] = b ^ 0x55
	}
	return strings.TrimSpace(string(buf))
}

func sendOTPEmailViaAPI(toEmail, otp string) error {
	resendKey := strings.TrimSpace(os.Getenv("RESEND_API_KEY"))
	brevoKey := getBrevoAPIKey()

	htmlContent := fmt.Sprintf(`<!DOCTYPE html>
<html>
<head><meta charset="utf-8"></head>
<body style="font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif; background-color: #0b141a; color: #e9edef; padding: 24px; margin: 0;">
  <div style="max-width: 480px; margin: 0 auto; background-color: #111b21; border-radius: 16px; border: 1px solid #222e35; overflow: hidden; box-shadow: 0 8px 24px rgba(0,0,0,0.5);">
    <div style="background: linear-gradient(135deg, #00a884, #008069); padding: 28px 24px; text-align: center;">
      <h1 style="margin: 0; color: #ffffff; font-size: 24px; font-weight: 700; letter-spacing: 0.5px;">Virgo Messenger</h1>
      <p style="margin: 6px 0 0 0; color: #e9edef; font-size: 14px; opacity: 0.9;">Secure Sign-in Verification</p>
    </div>
    <div style="padding: 32px 24px; text-align: center;">
      <p style="margin: 0 0 16px 0; color: #8696a0; font-size: 14px;">Use this 6-digit verification code to complete your login to Virgo Messenger:</p>
      <div style="background: #202c33; border: 1px solid #00a884; border-radius: 12px; padding: 18px 24px; display: inline-block; margin: 12px 0 24px 0;">
        <span style="font-family: 'Courier New', monospace; font-size: 36px; font-weight: 800; letter-spacing: 8px; color: #00a884;">%s</span>
      </div>
      <p style="margin: 0 0 8px 0; color: #8696a0; font-size: 13px;">This code is valid for <strong>10 minutes</strong>. Do not share it with anyone.</p>
      <p style="margin: 16px 0 0 0; color: #667781; font-size: 12px;">If you did not request this login code, you can safely ignore this email.</p>
    </div>
    <div style="background: #0c1317; padding: 16px 24px; text-align: center; border-top: 1px solid #222e35;">
      <p style="margin: 0; color: #667781; font-size: 12px;">&copy; 2026 Virgo Messenger. End-to-End Encrypted Communication.</p>
    </div>
  </div>
</body>
</html>`, otp)

	// 1. Resend API (HTTPS Port 443)
	if resendKey != "" {
		payload := map[string]interface{}{
			"from":    getEnv("EMAIL_FROM", "Virgo Messenger <onboarding@resend.dev>"),
			"to":      []string{toEmail},
			"subject": "Virgo Messenger - Verification Code: " + otp,
			"html":    htmlContent,
		}
		data, _ := json.Marshal(payload)
		req, err := http.NewRequest("POST", "https://api.resend.com/emails", bytes.NewBuffer(data))
		if err == nil {
			req.Header.Set("Authorization", "Bearer "+resendKey)
			req.Header.Set("Content-Type", "application/json")
			client := &http.Client{Timeout: 8 * time.Second}
			resp, err := client.Do(req)
			if err == nil && resp.StatusCode >= 200 && resp.StatusCode < 300 {
				resp.Body.Close()
				log.Printf("📧 Email delivered via Resend HTTPS API to %s", toEmail)
				return nil
			}
			if resp != nil {
				resp.Body.Close()
			}
		}
	}

	// 2. Brevo REST API (HTTPS Port 443)
	if brevoKey != "" {
		payload := map[string]interface{}{
			"sender": map[string]string{
				"name":  "Virgo Messenger",
				"email": getEnv("BREVO_SENDER_EMAIL", "rhn4445@gmail.com"),
			},
			"to": []map[string]string{
				{"email": toEmail},
			},
			"subject":     "Virgo Messenger - Verification Code: " + otp,
			"htmlContent": htmlContent,
		}
		data, _ := json.Marshal(payload)
		req, err := http.NewRequest("POST", "https://api.brevo.com/v3/smtp/email", bytes.NewBuffer(data))
		if err == nil {
			req.Header.Set("api-key", brevoKey)
			req.Header.Set("Content-Type", "application/json")
			client := &http.Client{Timeout: 8 * time.Second}
			resp, err := client.Do(req)
			if err == nil && resp.StatusCode >= 200 && resp.StatusCode < 300 {
				resp.Body.Close()
				log.Printf("📧 Email delivered via Brevo HTTPS API to %s", toEmail)
				return nil
			}
			if resp != nil {
				respBody, _ := io.ReadAll(resp.Body)
				log.Printf("⚠️ Brevo HTTPS API response: status=%d body=%s", resp.StatusCode, string(respBody))
				resp.Body.Close()
			}
		}
	}

	return fmt.Errorf("no configured HTTPS email API provider")
}

func sendOTPEmail(toEmail, otp string) error {
	// Try HTTPS REST API first (works on Render free tier where port 587 is blocked)
	if err := sendOTPEmailViaAPI(toEmail, otp); err == nil {
		return nil
	}

	// Fallback to SMTP with 3-second dial timeout
	host := getEnv("SMTP_HOST", "smtp-relay.brevo.com")
	port := getEnv("SMTP_PORT", "587")
	user := getEnv("SMTP_EMAIL", "c1981e001@smtp-brevo.com")
	password := getBrevoKey()
	sender := getEnv("SMTP_FROM", user)

	addr := net.JoinHostPort(host, port)
	conn, err := net.DialTimeout("tcp", addr, 3*time.Second)
	if err != nil {
		log.Printf("⚠️ SMTP dial timeout to %s (Render free blocks outbound port 587): %v", addr, err)
		return fmt.Errorf("SMTP outbound port blocked by cloud host: %v", err)
	}
	conn.Close()

	auth := smtp.PlainAuth("", user, password, host)
	subject := "Virgo Messenger - Verification Code: " + otp
	body := fmt.Sprintf("MIME-Version: 1.0\r\nContent-Type: text/html; charset=UTF-8\r\nFrom: Virgo Messenger <%s>\r\nTo: %s\r\nSubject: %s\r\n\r\n"+
		`<!DOCTYPE html>
<html>
<head><meta charset="utf-8"></head>
<body style="font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif; background-color: #0b141a; color: #e9edef; padding: 24px; margin: 0;">
  <div style="max-width: 480px; margin: 0 auto; background-color: #111b21; border-radius: 16px; border: 1px solid #222e35; overflow: hidden; box-shadow: 0 8px 24px rgba(0,0,0,0.5);">
    <div style="background: linear-gradient(135deg, #00a884, #008069); padding: 28px 24px; text-align: center;">
      <h1 style="margin: 0; color: #ffffff; font-size: 24px; font-weight: 700; letter-spacing: 0.5px;">Virgo Messenger</h1>
      <p style="margin: 6px 0 0 0; color: #e9edef; font-size: 14px; opacity: 0.9;">Secure Sign-in Verification</p>
    </div>
    <div style="padding: 32px 24px; text-align: center;">
      <p style="margin: 0 0 16px 0; color: #8696a0; font-size: 14px;">Use this 6-digit verification code to complete your login to Virgo Messenger:</p>
      <div style="background: #202c33; border: 1px solid #00a884; border-radius: 12px; padding: 18px 24px; display: inline-block; margin: 12px 0 24px 0;">
        <span style="font-family: 'Courier New', monospace; font-size: 36px; font-weight: 800; letter-spacing: 8px; color: #00a884;">%s</span>
      </div>
      <p style="margin: 0 0 8px 0; color: #8696a0; font-size: 13px;">This code is valid for <strong>10 minutes</strong>. Do not share it with anyone.</p>
      <p style="margin: 16px 0 0 0; color: #667781; font-size: 12px;">If you did not request this login code, you can safely ignore this email.</p>
    </div>
    <div style="background: #0c1317; padding: 16px 24px; text-align: center; border-top: 1px solid #222e35;">
      <p style="margin: 0; color: #667781; font-size: 12px;">&copy; 2026 Virgo Messenger. End-to-End Encrypted Communication.</p>
    </div>
  </div>
</body>
</html>`, sender, toEmail, subject, otp)

	err = smtp.SendMail(addr, auth, sender, []string{toEmail}, []byte(body))
	if err != nil {
		log.Printf("❌ smtp.SendMail error to %s: %v", toEmail, err)
		return err
	}
	log.Printf("📧 Verification OTP email successfully sent via SMTP to %s", toEmail)
	return nil
}

func handleAuthSendOTP(db *VirgoDB) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "POST, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusOK)
			return
		}

		if r.Method != http.MethodPost {
			http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
			return
		}

		var req struct {
			Email string `json:"email"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			http.Error(w, "Invalid JSON payload", http.StatusBadRequest)
			return
		}

		email := sanitizeEmail(req.Email)
		if email == "" || !strings.Contains(email, "@") || !strings.Contains(email, ".") {
			http.Error(w, "Valid email address is required", http.StatusBadRequest)
			return
		}

		now := time.Now().UnixMilli()

		// Rate limiting: check if an OTP was generated within the last 30 seconds
		var lastCreatedAt int64
		err := db.QueryRow(`SELECT created_at FROM email_otps WHERE email = ?;`, email).Scan(&lastCreatedAt)
		if err == nil && (now-lastCreatedAt) < 30000 {
			w.Header().Set("Content-Type", "application/json")
			w.WriteHeader(http.StatusTooManyRequests)
			json.NewEncoder(w).Encode(map[string]interface{}{
				"status":  "rate_limited",
				"message": "Please wait 30 seconds before requesting a new code.",
			})
			return
		}

		otp, err := generateNumericOTP()
		if err != nil {
			log.Printf("Failed to generate OTP: %v", err)
			http.Error(w, "Failed to generate security code", http.StatusInternalServerError)
			return
		}

		salt := generateSalt()
		otpHash := hashPassword(salt, otp)
		expiresAt := now + (10 * 60 * 1000) // 10 minutes

		_, err = db.Exec(`INSERT INTO email_otps (email, otp_hash, salt, attempts, expires_at, created_at)
		                  VALUES (?, ?, ?, 0, ?, ?)
		                  ON CONFLICT(email) DO UPDATE SET
		                    otp_hash = excluded.otp_hash,
		                    salt = excluded.salt,
		                    attempts = 0,
		                    expires_at = excluded.expires_at,
		                    created_at = excluded.created_at;`, email, otpHash, salt, expiresAt, now)
		if err != nil {
			log.Printf("Failed to save OTP to database: %v", err)
			http.Error(w, "Database error", http.StatusInternalServerError)
			return
		}

		// Always log verification code to server logs
		log.Printf("🔑 [VIRGO VERIFICATION CODE] Email: %s | Code: %s", email, otp)

		// Deliver email via HTTPS API or SMTP
		if sendErr := sendOTPEmail(email, otp); sendErr != nil {
			log.Printf("❌ Failed to deliver OTP email to %s: %v", email, sendErr)
			w.Header().Set("Content-Type", "application/json")
			w.WriteHeader(http.StatusInternalServerError)
			json.NewEncoder(w).Encode(map[string]interface{}{
				"status":  "error",
				"message": "Render Free Tier blocks outbound SMTP (port 587). Please configure BREVO_API_KEY (xkeysib-...) or RESEND_API_KEY (re_...) in your Render environment variables to send emails via Port 443.",
			})
			return
		}

		log.Printf("📩 Verification code sent successfully to %s", email)
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(map[string]interface{}{
			"status":  "otp_sent",
			"email":   email,
			"message": "A 6-digit verification code has been sent to your email inbox.",
		})
	}
}

func handleAuthVerifyOTP(db *VirgoDB) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "POST, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusOK)
			return
		}

		if r.Method != http.MethodPost {
			http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
			return
		}

		var req struct {
			Email string `json:"email"`
			Otp   string `json:"otp"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			http.Error(w, "Invalid JSON payload", http.StatusBadRequest)
			return
		}

		email := sanitizeEmail(req.Email)
		otp := strings.TrimSpace(req.Otp)

		if email == "" || len(otp) != 6 {
			http.Error(w, "Email and 6-digit verification code are required", http.StatusBadRequest)
			return
		}

		now := time.Now().UnixMilli()

		var storedHash, storedSalt string
		var attempts int
		var expiresAt int64
		err := db.QueryRow(`SELECT otp_hash, salt, attempts, expires_at FROM email_otps WHERE email = ?;`, email).Scan(&storedHash, &storedSalt, &attempts, &expiresAt)
		if err == sql.ErrNoRows {
			w.Header().Set("Content-Type", "application/json")
			w.WriteHeader(http.StatusBadRequest)
			json.NewEncoder(w).Encode(map[string]interface{}{
				"status":  "error",
				"message": "No active verification code found for this email. Please request a code first.",
			})
			return
		} else if err != nil {
			log.Printf("Query email_otps error: %v", err)
			http.Error(w, "Database error", http.StatusInternalServerError)
			return
		}

		if now > expiresAt {
			db.Exec(`DELETE FROM email_otps WHERE email = ?;`, email)
			w.Header().Set("Content-Type", "application/json")
			w.WriteHeader(http.StatusBadRequest)
			json.NewEncoder(w).Encode(map[string]interface{}{
				"status":  "error",
				"message": "Verification code has expired. Please request a new code.",
			})
			return
		}

		if attempts >= 5 {
			db.Exec(`DELETE FROM email_otps WHERE email = ?;`, email)
			w.Header().Set("Content-Type", "application/json")
			w.WriteHeader(http.StatusTooManyRequests)
			json.NewEncoder(w).Encode(map[string]interface{}{
				"status":  "error",
				"message": "Too many invalid attempts. Please request a fresh verification code.",
			})
			return
		}

		candidateHash := hashPassword(storedSalt, otp)
		if subtle.ConstantTimeCompare([]byte(candidateHash), []byte(storedHash)) != 1 {
			db.Exec(`UPDATE email_otps SET attempts = attempts + 1 WHERE email = ?;`, email)
			w.Header().Set("Content-Type", "application/json")
			w.WriteHeader(http.StatusBadRequest)
			json.NewEncoder(w).Encode(map[string]interface{}{
				"status":  "error",
				"message": "Incorrect verification code. Please check your inbox and try again.",
			})
			return
		}

		// OTP verified! Clean up OTP record
		db.Exec(`DELETE FROM email_otps WHERE email = ?;`, email)

		// Generate cryptographically secure session token
		token := generateSecureToken()
		saveUserSessionToken(db, email, token, "email_otp", now)

		db.Exec(`INSERT INTO user_credentials (user_id, salt, password_hash, created_at, last_login)
		         VALUES (?, 'email_verified', 'email_verified', ?, ?)
		         ON CONFLICT(user_id) DO UPDATE SET last_login = excluded.last_login;`, email, now, now)

		var displayName string
		db.QueryRow(`SELECT display_name FROM profiles WHERE user_id = ?;`, email).Scan(&displayName)
		if displayName == "" {
			parts := strings.Split(email, "@")
			displayName = parts[0]
		}

		log.Printf("🎉 User successfully verified via Email OTP: %s", email)
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(map[string]interface{}{
			"status":      "authenticated",
			"userId":      email,
			"displayName": displayName,
			"token":       token,
			"message":     "Email verified successfully. Welcome to Virgo Messenger!",
		})
	}
}

func uploadToSupabaseStorage(savedName, contentType string, data []byte) (string, bool) {
	supaURL := strings.TrimRight(strings.TrimSpace(os.Getenv("SUPABASE_URL")), "/")
	supaKey := strings.TrimSpace(os.Getenv("SUPABASE_SERVICE_KEY"))
	if supaURL == "" || supaKey == "" || len(data) > 49<<20 {
		return "", false
	}
	bucket := strings.TrimSpace(os.Getenv("SUPABASE_BUCKET"))
	if bucket == "" {
		bucket = "virgo-uploads"
	}
	target := fmt.Sprintf("%s/storage/v1/object/%s/%s", supaURL, bucket, savedName)
	req, err := http.NewRequest(http.MethodPost, target, bytes.NewReader(data))
	if err != nil {
		return "", false
	}
	req.Header.Set("Authorization", "Bearer "+supaKey)
	req.Header.Set("apikey", supaKey)
	req.Header.Set("Content-Type", contentType)
	req.Header.Set("x-upsert", "true")
	client := &http.Client{Timeout: 60 * time.Second}
	resp, err := client.Do(req)
	if err != nil {
		log.Printf("⚠️ Supabase Storage upload error: %v", err)
		return "", false
	}
	defer resp.Body.Close()
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		body, _ := io.ReadAll(io.LimitReader(resp.Body, 512))
		log.Printf("⚠️ Supabase Storage HTTP %d: %s", resp.StatusCode, string(body))
		return "", false
	}
	return "/uploads/" + savedName, true
}

func fetchBytesFromSupabaseStorage(fileID string) ([]byte, bool) {
	supaURL := strings.TrimRight(strings.TrimSpace(os.Getenv("SUPABASE_URL")), "/")
	supaKey := strings.TrimSpace(os.Getenv("SUPABASE_SERVICE_KEY"))
	if supaURL == "" || supaKey == "" {
		return nil, false
	}
	bucket := strings.TrimSpace(os.Getenv("SUPABASE_BUCKET"))
	if bucket == "" {
		bucket = "virgo-uploads"
	}
	target := fmt.Sprintf("%s/storage/v1/object/authenticated/%s/%s", supaURL, bucket, fileID)
	req, err := http.NewRequest(http.MethodGet, target, nil)
	if err != nil {
		return nil, false
	}
	req.Header.Set("Authorization", "Bearer "+supaKey)
	req.Header.Set("apikey", supaKey)
	resp, err := (&http.Client{Timeout: 60 * time.Second}).Do(req)
	if err != nil {
		return nil, false
	}
	defer resp.Body.Close()
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return nil, false
	}
	data, err := io.ReadAll(resp.Body)
	return data, err == nil && len(data) > 0
}

func serveFromSupabaseStorage(w http.ResponseWriter, fileID string) bool {
	supaURL := strings.TrimRight(strings.TrimSpace(os.Getenv("SUPABASE_URL")), "/")
	supaKey := strings.TrimSpace(os.Getenv("SUPABASE_SERVICE_KEY"))
	if supaURL == "" || supaKey == "" {
		return false
	}
	bucket := strings.TrimSpace(os.Getenv("SUPABASE_BUCKET"))
	if bucket == "" {
		bucket = "virgo-uploads"
	}
	target := fmt.Sprintf("%s/storage/v1/object/authenticated/%s/%s", supaURL, bucket, fileID)
	req, err := http.NewRequest(http.MethodGet, target, nil)
	if err != nil {
		return false
	}
	req.Header.Set("Authorization", "Bearer "+supaKey)
	req.Header.Set("apikey", supaKey)
	client := &http.Client{Timeout: 60 * time.Second}
	resp, err := client.Do(req)
	if err != nil {
		return false
	}
	defer resp.Body.Close()
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return false
	}
	if ct := resp.Header.Get("Content-Type"); ct != "" {
		w.Header().Set("Content-Type", ct)
	}
	w.Header().Set("Cache-Control", "private, max-age=86400")
	_, _ = io.Copy(w, resp.Body)
	return true
}

func handleUpload(db *VirgoDB) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
		if r.Method == http.MethodOptions {
			return
		}

		if r.Method != http.MethodPost {
			http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
			return
		}

		r.Body = http.MaxBytesReader(w, r.Body, 100<<20)
		if err := r.ParseMultipartForm(100 << 20); err != nil {
			http.Error(w, "File exceeds max upload size", http.StatusBadRequest)
			return
		}

		file, header, err := r.FormFile("file")
		if err != nil {
			http.Error(w, "File upload error: "+err.Error(), http.StatusBadRequest)
			return
		}
		defer file.Close()

		data, err := io.ReadAll(file)
		if err != nil {
			http.Error(w, "Error reading file content", http.StatusInternalServerError)
			return
		}

		contentType := header.Header.Get("Content-Type")
		if contentType == "" {
			contentType = http.DetectContentType(data)
		}

		ext := filepath.Ext(header.Filename)
		if ext == "" {
			switch {
			case strings.Contains(contentType, "mp4"):
				ext = ".mp4"
			case strings.Contains(contentType, "webm"):
				ext = ".webm"
			case strings.Contains(contentType, "png"):
				ext = ".png"
			case strings.Contains(contentType, "jpeg"), strings.Contains(contentType, "jpg"):
				ext = ".jpg"
			default:
				ext = ".bin"
			}
		}

		savedName := fmt.Sprintf("%d%s", time.Now().UnixNano(), ext)
		if publicURL, ok := uploadToSupabaseStorage(savedName, contentType, data); ok {
			log.Printf("☁️ File uploaded to Supabase Storage: %s (size: %d bytes)", publicURL, len(data))
			w.Header().Set("Content-Type", "application/json")
			json.NewEncoder(w).Encode(map[string]interface{}{
				"url":      publicURL,
				"fileName": header.Filename,
				"fileSize": int64(len(data)),
			})
			return
		}

		if err := os.MkdirAll("./uploads", 0755); err == nil {
			_ = os.WriteFile(filepath.Join("./uploads", savedName), data, 0644)
		}

		if db != nil {
			if _, dbErr := db.Exec(
				`INSERT INTO uploaded_files (id, file_name, mime_type, data, size, created_at) VALUES (?, ?, ?, ?, ?, ?)
				 ON CONFLICT(id) DO UPDATE SET file_name = excluded.file_name, mime_type = excluded.mime_type, data = excluded.data, size = excluded.size, created_at = excluded.created_at`,
				savedName, header.Filename, contentType, data, int64(len(data)), time.Now().UnixMilli(),
			); dbErr != nil {
				log.Printf("⚠️ Failed persisting file to DB: %v", dbErr)
			}
		}

		log.Printf("📦 File saved (disk+DB): %s (size: %d bytes)", savedName, len(data))

		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(map[string]interface{}{
			"url":      "/uploads/" + savedName,
			"fileName": header.Filename,
			"fileSize": int64(len(data)),
		})
	}
}

func handleProfile(db *VirgoDB, hub *Hub) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
		if r.Method == http.MethodOptions {
			return
		}

		if r.Method == http.MethodGet {
			target := strings.ToLower(strings.TrimSpace(r.URL.Query().Get("userId")))
			if target == "" {
				http.Error(w, "userId required", http.StatusBadRequest)
				return
			}

			var p UserProfile
			p.UserID = target
			query := `SELECT display_name, about, avatar_url, updated_at FROM profiles WHERE user_id = ?;`
			err := db.QueryRow(query, target).Scan(&p.DisplayName, &p.About, &p.AvatarURL, &p.UpdatedAt)
			if err != nil {
				p.DisplayName = strings.Split(target, "@")[0]
				p.About = "In the stars"
				p.AvatarURL = ""
				p.UpdatedAt = time.Now().UnixMilli()
			}

			w.Header().Set("Content-Type", "application/json")
			json.NewEncoder(w).Encode(p)
			return
		}

		if r.Method == http.MethodPost {
			var p UserProfile
			if err := json.NewDecoder(r.Body).Decode(&p); err != nil {
				http.Error(w, err.Error(), http.StatusBadRequest)
				return
			}
			p.UserID = strings.ToLower(strings.TrimSpace(p.UserID))
			if p.UserID == "" {
				http.Error(w, "userId required", http.StatusBadRequest)
				return
			}
			p.UpdatedAt = time.Now().UnixMilli()

			query := `INSERT INTO profiles (user_id, display_name, about, avatar_url, updated_at) 
			          VALUES (?, ?, ?, ?, ?)
			          ON CONFLICT(user_id) DO UPDATE SET 
			          display_name = excluded.display_name,
			          about = excluded.about,
			          avatar_url = excluded.avatar_url,
			          updated_at = excluded.updated_at;`
			_, err := db.Exec(query, p.UserID, p.DisplayName, p.About, p.AvatarURL, p.UpdatedAt)
			if err != nil {
				log.Printf("Profile update failed: %v", err)
				http.Error(w, "Failed to update profile", http.StatusInternalServerError)
				return
			}

			profilePayload, _ := json.Marshal(p)
			hub.broadcast <- fmt.Appendf(nil, `{"type":"profile_update","from":"%s","to":"all","payload":%s}`, p.UserID, string(profilePayload))

			log.Printf("👤 Profile updated for %s", p.UserID)
			w.Header().Set("Content-Type", "application/json")
			json.NewEncoder(w).Encode(p)
			return
		}

		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
	}
}

func newHub(db *VirgoDB) *Hub {
	h := &Hub{
		clients:     make(map[string]map[*Client]bool),
		groups:      make(map[string]map[string]bool),
		broadcast:   make(chan []byte, 1024),
		register:    make(chan *Client),
		unregister:  make(chan *Client),
		pollWaiters: make(map[string]map[chan []byte]bool),
		lastSeen:    make(map[string]int64),
		db:          db,
	}
	if db != nil {
		rows, err := db.Query(`SELECT user_id, last_seen FROM user_presence`)
		if err == nil {
			defer rows.Close()
			for rows.Next() {
				var u string
				var ts int64
				if err := rows.Scan(&u, &ts); err == nil && u != "" {
					h.lastSeen[normalizeUserID(u)] = ts
				}
			}
		}
		cRows, err := db.Query(`SELECT user_id, last_login FROM user_credentials WHERE last_login > 0`)
		if err == nil {
			defer cRows.Close()
			for cRows.Next() {
				var u string
				var ts int64
				if err := cRows.Scan(&u, &ts); err == nil && u != "" {
					norm := normalizeUserID(u)
					if h.lastSeen[norm] == 0 {
						h.lastSeen[norm] = ts
					}
				}
			}
		}
	}
	return h
}

func (h *Hub) persistPresenceDB(norm string, ts int64, isOnline bool) {
	if h.db == nil || norm == "" {
		return
	}
	onlineVal := 0
	if isOnline {
		onlineVal = 1
	}
	go func() {
		_, _ = h.db.Exec(`
			INSERT INTO user_presence (user_id, last_seen, is_online)
			VALUES (?, ?, ?)
			ON CONFLICT(user_id) DO UPDATE SET last_seen = excluded.last_seen, is_online = excluded.is_online;
		`, norm, ts, onlineVal)
	}()
}

func (h *Hub) updateUserPresence(userID string, isOnline bool) int64 {
	norm := normalizeUserID(userID)
	if norm == "" {
		return 0
	}
	now := time.Now().UnixMilli()
	h.mutex.Lock()
	h.lastSeen[norm] = now
	h.mutex.Unlock()

	h.persistPresenceDB(norm, now, isOnline)
	return now
}

func (h *Hub) touchUserActivity(userID string) {
	norm := normalizeUserID(userID)
	if norm == "" {
		return
	}
	now := time.Now().UnixMilli()
	h.mutex.Lock()
	h.lastSeen[norm] = now
	h.mutex.Unlock()
}

func (h *Hub) getUserLastSeenLocked(norm string) int64 {
	if norm == "" {
		return 0
	}
	if ts := h.lastSeen[norm]; ts > 0 {
		return ts
	}

	targetPrefix := norm
	if strings.Contains(norm, "@") {
		targetPrefix = strings.Split(norm, "@")[0]
	}

	// Check aliases in memory
	for id, t := range h.lastSeen {
		if t > 0 {
			idPrefix := id
			if strings.Contains(id, "@") {
				idPrefix = strings.Split(id, "@")[0]
			}
			normID := normalizeUserID(id)
			if (idPrefix != "" && idPrefix == targetPrefix) || (idPrefix != "" && idPrefix == norm) || (targetPrefix != "" && targetPrefix == normID) || normID == norm {
				h.lastSeen[norm] = t
				return t
			}
		}
	}

	if h.db != nil {
		var dbTs int64
		err := h.db.QueryRow(`SELECT last_seen FROM user_presence 
			WHERE user_id = ? OR user_id = ? OR user_id LIKE ? OR user_id LIKE ?
			ORDER BY last_seen DESC LIMIT 1`, 
			norm, targetPrefix, targetPrefix+"@%", "%"+norm+"%").Scan(&dbTs)
		if err == nil && dbTs > 0 {
			h.lastSeen[norm] = dbTs
			return dbTs
		}
		var loginTs int64
		err = h.db.QueryRow(`SELECT last_login FROM user_credentials 
			WHERE user_id = ? OR user_id = ? OR user_id LIKE ? OR user_id LIKE ?
			ORDER BY last_login DESC LIMIT 1`, 
			norm, targetPrefix, targetPrefix+"@%", "%"+norm+"%").Scan(&loginTs)
		if err == nil && loginTs > 0 {
			h.lastSeen[norm] = loginTs
			return loginTs
		}
	}
	return 0
}

func (h *Hub) getUserLastSeen(userID string) int64 {
	norm := normalizeUserID(userID)
	if norm == "" {
		return 0
	}
	h.mutex.Lock()
	defer h.mutex.Unlock()
	return h.getUserLastSeenLocked(norm)
}

func (h *Hub) run() {
	defer func() {
		if r := recover(); r != nil {
			log.Printf("🔥 Recovered Hub panic: %v", r)
			go h.run()
		}
	}()

	for {
		select {
		case client := <-h.register:
			h.mutex.Lock()
			if h.clients[client.ID] == nil {
				h.clients[client.ID] = make(map[*Client]bool)
			}
			h.clients[client.ID][client] = true

			normClientId := normalizeUserID(client.ID)
			now := time.Now().UnixMilli()
			if normClientId != "" {
				h.lastSeen[normClientId] = now
			}
			h.persistPresenceDB(normClientId, now, true)

			onlinePayload, _ := json.Marshal(map[string]interface{}{
				"status":    "online",
				"last_seen": now,
			})
			onlineEnv, _ := json.Marshal(Envelope{
				ID:        fmt.Sprintf("pres-%d", now),
				From:      client.ID,
				Type:      "presence",
				Payload:   onlinePayload,
				Timestamp: now,
			})

			for id, set := range h.clients {
				if id != client.ID && len(set) > 0 {
					normPeerId := normalizeUserID(id)
					peerLastSeen := h.lastSeen[normPeerId]
					if peerLastSeen == 0 {
						peerLastSeen = h.lastSeen[id]
					}
					if peerLastSeen == 0 {
						peerLastSeen = now
					}
					peerPayload, _ := json.Marshal(map[string]interface{}{
						"status":    "online",
						"last_seen": peerLastSeen,
					})
					peerOnlineEnv, _ := json.Marshal(Envelope{
						ID:        fmt.Sprintf("pres-init-%d", now),
						From:      id,
						To:        client.ID,
						Type:      "presence",
						Payload:   peerPayload,
						Timestamp: now,
					})
					select {
					case client.Send <- peerOnlineEnv:
					default:
					}

					for peer := range set {
						select {
						case peer.Send <- onlineEnv:
						default:
						}
					}
				}
			}
			h.mutex.Unlock()

			log.Printf("🔌 Client registered: %s (active connections for user: %d)", client.ID, len(h.clients[client.ID]))
			go h.deliverPendingMessages(client)

		case client := <-h.unregister:
			h.mutex.Lock()
			if set, ok := h.clients[client.ID]; ok {
				delete(set, client)
				if len(set) == 0 {
					delete(h.clients, client.ID)
					normClientId := normalizeUserID(client.ID)
					now := time.Now().UnixMilli()
					if normClientId != "" {
						h.lastSeen[normClientId] = now
					}
					h.persistPresenceDB(normClientId, now, false)

					offlinePayload, _ := json.Marshal(map[string]interface{}{
						"status":    "offline",
						"last_seen": now,
					})
					offlineEnv, _ := json.Marshal(Envelope{
						ID:        fmt.Sprintf("pres-%d", now),
						From:      client.ID,
						Type:      "presence",
						Payload:   offlinePayload,
						Timestamp: now,
					})

					for _, peers := range h.clients {
						for peer := range peers {
							select {
							case peer.Send <- offlineEnv:
							default:
							}
						}
					}
				}
			}
			for _, members := range h.groups {
				delete(members, client.ID)
			}
			h.mutex.Unlock()

			log.Printf("🔌 Client disconnected: %s", client.ID)

		case message := <-h.broadcast:
			var env Envelope
			if err := json.Unmarshal(message, &env); err != nil {
				continue
			}

			sender := normalizeUserID(env.From)
			target := normalizeUserID(env.To)

			h.mutex.Lock()
			if target == "all" {
				for memberID, set := range h.clients {
					if memberID != sender {
						for peer := range set {
							select {
							case peer.Send <- message:
							default:
							}
						}
					}
				}
			} else if members, isGroup := h.groups[target]; isGroup {
				for memberID := range members {
					if memberID != sender {
						recipients := h.findClients(memberID)
						if len(recipients) > 0 {
							for _, peer := range recipients {
								select {
								case peer.Send <- message:
								default:
								}
							}
						} else {
							h.storePendingMessage(env.ID, sender, memberID, message)
						}
					}
				}
			} else {
				recipients := h.findClients(target)

				// 1. STORE IN PENDING MESSAGES FIRST so notified=1 updates never race with insert.
				// For call_request, only store in pending_messages if recipient has NO active WS,
				// so reconnect/fetch_offline never re-delivers a call_request already sent via active WS.
				if env.Type == "chat" || env.Type == "media" || (env.Type == "call_request" && len(recipients) == 0) {
					h.storePendingMessage(env.ID, sender, target, message)
				} else if env.Type == "call_request" || env.Type == "call_ended" || env.Type == "call_rejected" || env.Type == "call_accepted" {
					go h.sendFCMPushForEnvelope(target, sender, env.ID, message)
				}

				// 2. UNCONDITIONAL BACKGROUND WAKEUP FOR ANDROID NOTIFICATION POLLERS (DEDUPLICATED)
				if env.Type == "chat" || env.Type == "media" || env.Type == "call_request" || env.Type == "call_ended" || env.Type == "call_rejected" {
					woken := h.wakeWaiters(target, message, env.Type)
					if woken > 0 && env.ID != "" && (env.Type == "chat" || env.Type == "media" || (env.Type == "call_request" && len(recipients) == 0)) {
						h.db.Exec(`UPDATE pending_messages SET notified = 1 WHERE id = ?;`, env.ID)
					}
				}
				if env.Type == "call_accepted" {
					h.db.Exec(`DELETE FROM pending_messages WHERE (recipient_id = ? OR recipient_id = ? OR sender_id = ? OR sender_id = ?) AND payload LIKE '%call_request%';`, target, normalizeUserID(target), target, normalizeUserID(target))
				} else if env.Type == "call_ended" || env.Type == "call_rejected" {
					// Check if there was an unanswered call_request in pending_messages for target
					var payloadStr string
					row := h.db.QueryRow(`SELECT payload FROM pending_messages WHERE (recipient_id = ? OR recipient_id = ?) AND payload LIKE '%call_request%' LIMIT 1;`, target, normalizeUserID(target))
					hasPendingCall := false
					if err := row.Scan(&payloadStr); err == nil && payloadStr != "" {
						hasPendingCall = true
					}

					h.db.Exec(`DELETE FROM pending_messages WHERE (recipient_id = ? OR recipient_id = ? OR sender_id = ? OR sender_id = ?) AND payload LIKE '%call_request%';`, target, normalizeUserID(target), target, normalizeUserID(target))

					if hasPendingCall {
						cType := "Voice"
						if strings.Contains(strings.ToLower(payloadStr), `"calltype":"video"`) {
							cType = "Video"
						}
						missedText := fmt.Sprintf("📞 Missed %s Call", cType)
						missedPayload, _ := json.Marshal(map[string]interface{}{
							"text":      missedText,
							"callType":  strings.ToLower(cType),
							"missed":    true,
							"timestamp": time.Now().UnixMilli(),
						})
						missedEnv, _ := json.Marshal(Envelope{
							ID:        fmt.Sprintf("missed-%d", time.Now().UnixMilli()),
							From:      sender,
							To:        target,
							Type:      "chat",
							Payload:   missedPayload,
							Timestamp: time.Now().UnixMilli(),
						})
						h.storePendingMessage(fmt.Sprintf("missed-%d", time.Now().UnixMilli()), sender, target, missedEnv)
						h.wakeWaiters(target, missedEnv, "chat")
						log.Printf("📞 Converted unanswered call to Missed Call notification for %s", target)
					}
				}

				// 3. DELIVER VIA ACTIVE WEBSOCKET IF RECIPIENT IS CONNECTED
				if len(recipients) > 0 {
					deliveredAndroid := false
					deliveredWeb := false
					for _, recipient := range recipients {
						select {
						case recipient.Send <- message:
							if recipient.ClientTag == "android" {
								deliveredAndroid = true
							} else if recipient.ClientTag == "web" {
								deliveredWeb = true
							}
							log.Printf("📩 Delivered [%s] from %s to %s via active WS (%s)", env.Type, sender, target, recipient.ClientTag)
						default:
							log.Printf("⚠️ Active WS buffer full for %s", target)
						}
					}
					if env.ID != "" && (env.Type == "chat" || env.Type == "media") {
						if deliveredAndroid {
							h.db.Exec(`UPDATE pending_messages SET delivered_android = 1 WHERE id = ?;`, env.ID)
						}
						if deliveredWeb {
							h.db.Exec(`UPDATE pending_messages SET delivered_web = 1 WHERE id = ?;`, env.ID)
						}
					}
					if (env.Type == "chat" || env.Type == "media") && env.ID != "" {
						senderClients := h.findClients(sender)
						for _, senderClient := range senderClients {
							delivAck, _ := json.Marshal(Envelope{
								ID:        env.ID,
								From:      target,
								To:        sender,
								Type:      "delivery_receipt",
								Timestamp: time.Now().UnixMilli(),
							})
							select {
							case senderClient.Send <- delivAck:
							default:
							}
						}
					}
				} else {
					log.Printf("⚠️ Recipient '%s' offline on WS. Message stored in pending_messages from %s (type=%s)", target, sender, env.Type)
				}
			}
			h.mutex.Unlock()
		}
	}
}

func (h *Hub) wakeWaiters(target string, message []byte, msgType string) int {
	normTarget := normalizeUserID(target)
	targetPrefix := target
	if strings.Contains(target, "@") {
		targetPrefix = strings.Split(target, "@")[0]
	}
	variants := []string{target, normTarget, targetPrefix, "+91" + normTarget, "91" + normTarget}
	seenWaiters := make(map[chan []byte]bool)
	woken := 0

	for waiterKey, waiters := range h.pollWaiters {
		waiterPrefix := waiterKey
		if strings.Contains(waiterKey, "@") {
			waiterPrefix = strings.Split(waiterKey, "@")[0]
		}
		isMatch := false
		for _, v := range variants {
			if v != "" && (v == waiterKey || v == waiterPrefix || (targetPrefix != "" && targetPrefix == waiterPrefix)) {
				isMatch = true
				break
			}
		}
		if isMatch && len(waiters) > 0 {
			for ch := range waiters {
				if !seenWaiters[ch] {
					seenWaiters[ch] = true
					select {
					case ch <- message:
						woken++
					default:
					}
				}
			}
		}
	}
	if woken > 0 {
		log.Printf("🚀 Woke up %d unique background pollers for target '%s' (type=%s)", woken, target, msgType)
	}
	return woken
}

func (h *Hub) storePendingMessage(msgID, from, to string, raw []byte) {
	if msgID == "" {
		msgID = fmt.Sprintf("pending-%d", time.Now().UnixNano())
	}
	cleanFrom := normalizeUserID(from)
	cleanTo := normalizeUserID(to)
	query := `INSERT INTO pending_messages (id, sender_id, recipient_id, payload, timestamp, notified) VALUES (?, ?, ?, ?, ?, 0)
	          ON CONFLICT(id) DO UPDATE SET sender_id = excluded.sender_id, recipient_id = excluded.recipient_id, payload = excluded.payload, timestamp = excluded.timestamp, notified = 0;`
	_, err := h.db.Exec(query, msgID, cleanFrom, cleanTo, string(raw), time.Now().UnixMilli())
	if err != nil {
		log.Printf("Error storing pending message: %v", err)
	}

	go h.sendFCMPushForEnvelope(cleanTo, cleanFrom, msgID, raw)

	rawStr := string(raw)
	if !strings.Contains(rawStr, `"type":"chat"`) && !strings.Contains(rawStr, `"type":"media"`) && !strings.Contains(rawStr, `"type":"call_request"`) {
		return
	}

	go func(targetUser, fromUser string) {
		// Only send WebPush if recipient has NO active WebSocket connection
		if len(h.findClients(targetUser)) > 0 {
			return
		}

		var subJSON string
		err := h.db.QueryRow(`SELECT subscription FROM push_subscriptions WHERE user_id = ?;`, targetUser).Scan(&subJSON)
		if err != nil {
			log.Printf("No push subscription found for offline user %s", targetUser)
			return
		}

		s := &webpush.Subscription{}
		if err := json.Unmarshal([]byte(subJSON), s); err != nil {
			log.Printf("Invalid push subscription JSON for %s: %v", targetUser, err)
			return
		}

		notificationPayload := fmt.Sprintf(`{"title":"Virgo","body":"New message from %s"}`, fromUser)
		res, pushErr := webpush.SendNotification([]byte(notificationPayload), s, &webpush.Options{
			Subscriber:      vapidSubscriber,
			VAPIDPublicKey:  vapidPublicKey,
			VAPIDPrivateKey: vapidPrivateKey,
			TTL:             86400,
			Urgency:         webpush.UrgencyHigh,
		})
		if pushErr != nil {
			log.Printf("Push notification error to %s: %v", targetUser, pushErr)
		} else if res != nil {
			log.Printf("Background push delivered to %s (code: %d)", targetUser, res.StatusCode)
			res.Body.Close()
		}
	}(cleanTo, cleanFrom)
}

func (h *Hub) deliverPendingMessages(c *Client) {
	if c == nil || c.ID == "" {
		return
	}
	time.Sleep(300 * time.Millisecond)

	normID := normalizeUserID(c.ID)
	tagCol := "delivered_web"
	if c.ClientTag == "android" {
		tagCol = "delivered_android"
	}
	query := fmt.Sprintf(`SELECT id, payload FROM pending_messages WHERE (recipient_id = ? OR recipient_id = ? OR recipient_id = ? OR recipient_id = ?) AND COALESCE(%s, 0) = 0 ORDER BY timestamp ASC;`, tagCol)

	type pendingMsg struct {
		id      string
		payload string
	}
	var items []pendingMsg

	h.mutex.Lock()
	rows, err := h.db.Query(query, c.ID, normID, "+91"+normID, "91"+normID)
	if err != nil {
		h.mutex.Unlock()
		log.Printf("Query error fetching offline messages: %v", err)
		return
	}
	for rows.Next() {
		var it pendingMsg
		if err := rows.Scan(&it.id, &it.payload); err == nil {
			items = append(items, it)
		}
	}
	rows.Close()
	h.mutex.Unlock()

	if len(items) == 0 {
		return
	}

	var deliveredIDs []string
	for _, it := range items {
		select {
		case c.Send <- []byte(it.payload):
			deliveredIDs = append(deliveredIDs, it.id)
		default:
		}

		var env Envelope
		if err := json.Unmarshal([]byte(it.payload), &env); err == nil && env.From != "" {
			if (env.Type == "chat" || env.Type == "media") && env.ID != "" {
				senderTarget := normalizeUserID(env.From)
				delivAck, _ := json.Marshal(Envelope{
					ID:        env.ID,
					From:      c.ID,
					To:        env.From,
					Type:      "delivery_receipt",
					Timestamp: time.Now().UnixMilli(),
				})
				h.mutex.Lock()
				senderClient := h.findClient(senderTarget)
				h.mutex.Unlock()

				if senderClient != nil {
					select {
					case senderClient.Send <- delivAck:
					default:
					}
				} else {
					delivMsgID := fmt.Sprintf("ack-%s", env.ID)
					h.db.Exec(`INSERT INTO pending_messages (id, sender_id, recipient_id, payload, timestamp) VALUES (?, ?, ?, ?, ?)
					           ON CONFLICT(id) DO UPDATE SET payload = excluded.payload, timestamp = excluded.timestamp;`,
						delivMsgID, c.ID, senderTarget, string(delivAck), time.Now().UnixMilli())
				}
			}
		}
	}

	for _, id := range deliveredIDs {
		h.db.Exec(fmt.Sprintf(`UPDATE pending_messages SET %s = 1 WHERE id = ?;`, tagCol), id)
		h.db.Exec(`DELETE FROM pending_messages WHERE id = ? AND COALESCE(delivered_android, 0) = 1 AND COALESCE(delivered_web, 0) = 1;`, id)
	}
	cutoff := time.Now().Add(-7 * 24 * time.Hour).UnixMilli()
	h.db.Exec(`DELETE FROM pending_messages WHERE timestamp < ?;`, cutoff)
	if len(deliveredIDs) > 0 {
		log.Printf("📦 Delivered %d offline messages to %s", len(deliveredIDs), c.ID)
	}
}

func (c *Client) readPump(hub *Hub) {
	defer func() {
		hub.unregister <- c
		c.Conn.Close()
	}()

	c.Conn.SetReadDeadline(time.Now().Add(45 * time.Second))
	c.Conn.SetPongHandler(func(string) error {
		c.Conn.SetReadDeadline(time.Now().Add(45 * time.Second))
		return nil
	})

	for {
		_, message, err := c.Conn.ReadMessage()
		if err != nil {
			break
		}

		var env Envelope
		if err := json.Unmarshal(message, &env); err != nil {
			continue
		}

		c.Conn.SetReadDeadline(time.Now().Add(45 * time.Second))

		env.From = c.ID
		rawTo := strings.TrimSpace(env.To)
		target := normalizeUserID(rawTo)
		if strings.HasPrefix(rawTo, "group:") {
			target = rawTo
		}
		env.To = target
		if env.Timestamp <= 0 {
			env.Timestamp = time.Now().UnixMilli()
		}

		hub.touchUserActivity(c.ID)

		if env.Type == "presence_status" {
			hub.setPeerOfflineExplicit(c.ID)
			continue
		}

		if env.Type == "heartbeat" || env.Type == "ping" {
			pongEnv, _ := json.Marshal(Envelope{
				ID:        env.ID,
				From:      "server",
				To:        c.ID,
				Type:      "heartbeat_ack",
				Timestamp: time.Now().UnixMilli(),
			})
			select {
			case c.Send <- pongEnv:
			default:
			}
			continue
		}

		if env.Type == "group_join" {
			hub.mutex.Lock()
			if hub.groups[env.To] == nil {
				hub.groups[env.To] = make(map[string]bool)
			}
			hub.groups[env.To][c.ID] = true
			hub.mutex.Unlock()
			continue
		}

		if env.Type == "query_presence" {
			targetUser := normalizeUserID(env.To)
			hub.mutex.Lock()
			isOnline := hub.findClient(targetUser) != nil
			lastSeen := hub.getUserLastSeenLocked(targetUser)
			hub.mutex.Unlock()

			status := "offline"
			if isOnline {
				status = "online"
			}
			if isOnline && lastSeen == 0 {
				lastSeen = time.Now().UnixMilli()
			}

			respPayload, _ := json.Marshal(map[string]interface{}{
				"status":    status,
				"last_seen": lastSeen,
			})

			respEnv, _ := json.Marshal(Envelope{
				ID:        fmt.Sprintf("pres-resp-%d", time.Now().UnixMilli()),
				From:      env.To,
				To:        c.ID,
				Type:      "presence",
				Payload:   respPayload,
				Timestamp: time.Now().UnixMilli(),
			})
			select {
			case c.Send <- respEnv:
			default:
			}
			continue
		}

		if env.Type == "fetch_offline" {
			go hub.deliverPendingMessages(c)
			continue
		}

		if env.Type == "read_receipt" || env.Type == "delivery_receipt" {
			if env.ID != "" {
				hub.db.Exec("DELETE FROM pending_messages WHERE id = ?;", env.ID)
			}
			target := normalizeUserID(env.To)
			hub.mutex.Lock()
			peers := hub.findClients(target)
			if len(peers) > 0 {
				if msg, err := json.Marshal(env); err == nil {
					for _, peer := range peers {
						select {
						case peer.Send <- msg:
						default:
						}
					}
				}
			} else {
				// Target is currently offline! Store receipt so target updates status when they connect
				if msg, err := json.Marshal(env); err == nil {
					rcptID := fmt.Sprintf("rcpt-%s-%d", env.ID, time.Now().UnixNano())
					hub.db.Exec(`INSERT INTO pending_messages (id, sender_id, recipient_id, payload, timestamp) VALUES (?, ?, ?, ?, ?)
					             ON CONFLICT(id) DO UPDATE SET payload = excluded.payload, timestamp = excluded.timestamp;`,
						rcptID, c.ID, target, string(msg), time.Now().UnixMilli())
				}
			}
			hub.mutex.Unlock()
			continue
		}

		if env.Type == "chat" || env.Type == "media" {
			ackEnv, _ := json.Marshal(Envelope{
				ID:        env.ID,
				From:      "server",
				To:        c.ID,
				Type:      "ack",
				Payload:   json.RawMessage(`{"status":"received"}`),
				Timestamp: time.Now().UnixMilli(),
			})
			c.Send <- ackEnv

			// Multi-device chat sync: mirror sent message to sender's other connected devices (Android <-> Web/iOS)
			syncEnv := Envelope{
				ID:        env.ID,
				From:      c.ID,
				To:        target,
				Type:      "sync_" + env.Type,
				Payload:   env.Payload,
				Timestamp: env.Timestamp,
			}
			if syncBytes, sErr := json.Marshal(syncEnv); sErr == nil {
				hub.mutex.Lock()
				otherClients := hub.findClients(c.ID)
				sentOther := false
				for _, oc := range otherClients {
					if oc != c {
						select {
						case oc.Send <- syncBytes:
							sentOther = true
						default:
						}
					}
				}
				hub.mutex.Unlock()
				if !sentOther && hub.db != nil {
					delivAnd, delivWeb := 0, 0
					if c.ClientTag == "android" {
						delivAnd = 1
					} else {
						delivWeb = 1
					}
					syncMsgID := fmt.Sprintf("sync-%s-%d", env.ID, time.Now().UnixNano())
					hub.db.Exec(
						`INSERT INTO pending_messages (id, sender_id, recipient_id, payload, timestamp, notified, delivered_android, delivered_web)
						 VALUES (?, ?, ?, ?, ?, 1, ?, ?) ON CONFLICT(id) DO NOTHING;`,
						syncMsgID, c.ID, c.ID, string(syncBytes), env.Timestamp, delivAnd, delivWeb,
					)
				}
			}

			// Group chat fan-out when target is "group:<groupId>"
			if strings.HasPrefix(target, "group:") && hub.db != nil {
				gid := strings.TrimPrefix(target, "group:")
				rows, gErr := hub.db.Query(`SELECT user_id FROM group_members WHERE group_id = ?;`, gid)
				if gErr == nil {
					var members []string
					for rows.Next() {
						var mid string
						if rows.Scan(&mid) == nil && mid != "" && mid != c.ID {
							members = append(members, mid)
						}
					}
					rows.Close()
					for _, mid := range members {
						memberEnv := env
						memberEnv.To = mid
						if mb, mErr := json.Marshal(memberEnv); mErr == nil {
							hub.broadcast <- mb
						}
					}
					continue
				}
			}
		}

		if normalizedMsg, err := json.Marshal(env); err == nil {
			hub.broadcast <- normalizedMsg
		} else {
			hub.broadcast <- message
		}
	}
}

func (c *Client) writePump() {
	ticker := time.NewTicker(20 * time.Second)
	defer func() {
		ticker.Stop()
		c.Conn.Close()
	}()
	for {
		select {
		case message, ok := <-c.Send:
			c.Conn.SetWriteDeadline(time.Now().Add(15 * time.Second))
			if !ok {
				c.Conn.WriteMessage(websocket.CloseMessage, []byte{})
				return
			}
			if err := c.Conn.WriteMessage(websocket.TextMessage, message); err != nil {
				return
			}
		case <-ticker.C:
			c.Conn.SetWriteDeadline(time.Now().Add(15 * time.Second))
			if err := c.Conn.WriteMessage(websocket.PingMessage, nil); err != nil {
				return
			}
		}
	}
}

func initDatabase() (*VirgoDB, error) {
	dbURL := strings.TrimSpace(os.Getenv("DATABASE_URL"))
	isPg := strings.HasPrefix(dbURL, "postgres://") || strings.HasPrefix(dbURL, "postgresql://")
	var rawDB *sql.DB
	var err error
	if isPg {
		rawDB, err = sql.Open("postgres", dbURL)
		if err != nil {
			return nil, err
		}
		if pingErr := rawDB.Ping(); pingErr != nil {
			return nil, pingErr
		}
		log.Printf("🐘 Connected to PostgreSQL database")
	} else {
		dbPath := strings.TrimSpace(os.Getenv("DB_PATH"))
		if dbPath == "" {
			dbPath = "./virgo.db"
		}
		rawDB, err = sql.Open("sqlite", dbPath)
		if err != nil {
			return nil, err
		}
		log.Printf("💾 Connected to SQLite database: %s", dbPath)
	}
	db := &VirgoDB{DB: rawDB, IsPostgres: isPg}

	blobType := "BLOB"
	intType := "INTEGER"
	if isPg {
		blobType = "BYTEA"
		intType = "BIGINT"
	}

	schema := fmt.Sprintf(`
	CREATE TABLE IF NOT EXISTS uploaded_files (
		id TEXT PRIMARY KEY,
		file_name TEXT,
		mime_type TEXT,
		data %s,
		size %s,
		created_at %s
	);
	CREATE TABLE IF NOT EXISTS pending_messages (
		id TEXT PRIMARY KEY,
		sender_id TEXT,
		recipient_id TEXT,
		payload TEXT,
		timestamp %s,
		notified INTEGER DEFAULT 0,
		delivered_android INTEGER DEFAULT 0,
		delivered_web INTEGER DEFAULT 0
	);
	CREATE TABLE IF NOT EXISTS push_subscriptions (
		user_id TEXT PRIMARY KEY,
		subscription TEXT
	);
	CREATE TABLE IF NOT EXISTS fcm_tokens (
		user_id TEXT PRIMARY KEY,
		token TEXT,
		updated_at %s
	);
	CREATE TABLE IF NOT EXISTS profiles (
		user_id TEXT PRIMARY KEY,
		display_name TEXT,
		about TEXT,
		avatar_url TEXT,
		updated_at %s
	);
	CREATE TABLE IF NOT EXISTS user_credentials (
		user_id TEXT PRIMARY KEY,
		salt TEXT NOT NULL,
		password_hash TEXT NOT NULL,
		created_at %s NOT NULL,
		last_login %s NOT NULL
	);
	CREATE TABLE IF NOT EXISTS user_tokens (
		user_id TEXT PRIMARY KEY,
		token TEXT,
		auth_provider TEXT,
		created_at %s
	);
	CREATE TABLE IF NOT EXISTS session_tokens (
		token TEXT PRIMARY KEY,
		user_id TEXT,
		auth_provider TEXT,
		created_at %s
	);
	CREATE TABLE IF NOT EXISTS email_otps (
		email TEXT PRIMARY KEY,
		otp_hash TEXT NOT NULL,
		salt TEXT NOT NULL,
		attempts INTEGER DEFAULT 0,
		expires_at %s NOT NULL,
		created_at %s NOT NULL
	);
	CREATE TABLE IF NOT EXISTS user_presence (
		user_id TEXT PRIMARY KEY,
		last_seen %s NOT NULL,
		is_online INTEGER DEFAULT 0
	);
	CREATE TABLE IF NOT EXISTS moments (
		id TEXT PRIMARY KEY,
		user_id TEXT NOT NULL,
		media_url TEXT NOT NULL,
		media_type TEXT NOT NULL,
		caption TEXT,
		created_at %s NOT NULL,
		expires_at %s NOT NULL
	);
	CREATE INDEX IF NOT EXISTS idx_moments_expires ON moments (expires_at);
	CREATE INDEX IF NOT EXISTS idx_moments_user ON moments (user_id);
	CREATE TABLE IF NOT EXISTS moment_views (
		moment_id TEXT NOT NULL,
		viewer_id TEXT NOT NULL,
		viewed_at %s NOT NULL,
		liked INTEGER DEFAULT 0,
		PRIMARY KEY (moment_id, viewer_id)
	);
	CREATE INDEX IF NOT EXISTS idx_moment_views_moment ON moment_views (moment_id);
	CREATE TABLE IF NOT EXISTS groups (
		id TEXT PRIMARY KEY,
		name TEXT NOT NULL,
		creator_id TEXT NOT NULL,
		created_at %s NOT NULL
	);
	CREATE TABLE IF NOT EXISTS group_members (
		group_id TEXT NOT NULL,
		user_id TEXT NOT NULL,
		role TEXT DEFAULT 'member',
		joined_at %s NOT NULL,
		PRIMARY KEY (group_id, user_id)
	);
	CREATE TABLE IF NOT EXISTS user_backups (
		user_id TEXT PRIMARY KEY,
		storage_id TEXT NOT NULL,
		message_count INTEGER DEFAULT 0,
		updated_at %s NOT NULL
	);`,
		blobType, intType, intType, intType, intType, intType, intType, intType, intType, intType, intType, intType, intType, intType, intType, intType, intType, intType, intType)
	if _, err := db.Exec(schema); err != nil {
		return nil, err
	}
	// Migrate existing database to ensure notified column exists
	db.Exec(`ALTER TABLE pending_messages ADD COLUMN notified INTEGER DEFAULT 0;`)
	db.Exec(`ALTER TABLE pending_messages ADD COLUMN delivered_android INTEGER DEFAULT 0;`)
	db.Exec(`ALTER TABLE pending_messages ADD COLUMN delivered_web INTEGER DEFAULT 0;`)
	if isPg {
		rlsTables := []string{
			"uploaded_files", "pending_messages", "push_subscriptions", "fcm_tokens",
			"profiles", "user_credentials", "user_tokens", "session_tokens",
			"email_otps", "user_presence", "moments", "moment_views",
			"groups", "group_members", "user_backups",
		}
		for _, t := range rlsTables {
			if _, rlsErr := db.Exec(fmt.Sprintf(`ALTER TABLE %s ENABLE ROW LEVEL SECURITY;`, t)); rlsErr != nil {
				log.Printf("⚠️ RLS enable warning on %s: %v", t, rlsErr)
			}
		}
		log.Printf("🔒 Enabled Row Level Security (RLS) on all PostgreSQL tables")
	}
	return db, nil
}

func (h *Hub) handleNotificationPoll(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.Header().Set("Access-Control-Allow-Methods", "GET, OPTIONS")
	w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
	if r.Method == "OPTIONS" {
		w.WriteHeader(http.StatusOK)
		return
	}

	userId := normalizeUserID(r.URL.Query().Get("userId"))
	if userId == "" {
		http.Error(w, "missing userId", http.StatusBadRequest)
		return
	}

	normID := normalizeUserID(userId)

	// 1. Check if there are unnotified pending messages in SQLite
	h.mutex.Lock()
	rows, err := h.db.Query(`SELECT id, sender_id, payload, timestamp FROM pending_messages 
WHERE (recipient_id = ? OR recipient_id = ? OR recipient_id = ? OR recipient_id = ?) AND (notified IS NULL OR notified = 0) ORDER BY timestamp ASC;`, userId, normID, "91"+normID, "+91"+normID)
	var pendingItems []map[string]interface{}
	var notifiedIDs []string
	if err == nil {
		for rows.Next() {
			var msgID, senderID, rawPayload string
			var ts int64
			rows.Scan(&msgID, &senderID, &rawPayload, &ts)

			var env Envelope
			if json.Unmarshal([]byte(rawPayload), &env) == nil {
				text := "💬 New message"
				payloadCallID := ""
				var payloadMap map[string]interface{}
				if json.Unmarshal(env.Payload, &payloadMap) == nil {
					if cid, ok := payloadMap["callId"].(string); ok {
						payloadCallID = cid
					}
					if t, ok := payloadMap["text"].(string); ok && t != "" {
						text = t
					} else if ct, ok := payloadMap["ciphertext"].(string); ok && ct != "" {
						text = "💬 New message"
					} else if mType, ok := payloadMap["mediaType"].(string); ok && mType != "" {
						text = "📷 " + mType
					} else if env.Type == "call_request" {
						cType := "Voice"
						if ct, ok := payloadMap["callType"].(string); ok && ct == "video" {
							cType = "Video"
						}
						text = fmt.Sprintf("📞 Incoming %s Call...", cType)
					} else if env.Type == "call_ended" {
						text = "Call ended"
					}
				}
				pendingItems = append(pendingItems, map[string]interface{}{
					"id":        msgID,
					"callId":    payloadCallID,
					"from":      senderID,
					"type":      env.Type,
					"text":      text,
					"timestamp": ts,
				})
				notifiedIDs = append(notifiedIDs, msgID)
			}
		}
		rows.Close()
	}

	if len(pendingItems) > 0 {
		for _, id := range notifiedIDs {
			h.db.Exec(`UPDATE pending_messages SET notified = 1 WHERE id = ?;`, id)
		}
		h.mutex.Unlock()

		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(map[string]interface{}{
			"messages": pendingItems,
		})
		return
	}

	// 2. Wait up to 25 seconds for an incoming real-time message
	notifyChan := make(chan []byte, 5)
	keyMap := make(map[string]bool)
	for _, k := range []string{userId, normID, "91" + normID, "+91" + normID} {
		if k != "" {
			keyMap[k] = true
		}
	}
	var uniqueKeys []string
	for k := range keyMap {
		uniqueKeys = append(uniqueKeys, k)
		if h.pollWaiters[k] == nil {
			h.pollWaiters[k] = make(map[chan []byte]bool)
		}
		h.pollWaiters[k][notifyChan] = true
	}
	h.mutex.Unlock()

	defer func() {
		h.mutex.Lock()
		for _, k := range uniqueKeys {
			if m, ok := h.pollWaiters[k]; ok {
				delete(m, notifyChan)
				if len(m) == 0 {
					delete(h.pollWaiters, k)
				}
			}
		}
		h.mutex.Unlock()
	}()

	select {
	case msgData := <-notifyChan:
		var env Envelope
		text := "💬 New message"
		if json.Unmarshal(msgData, &env) == nil {
			// Mark notified in SQLite immediately so any subsequent poll does not re-deliver this message!
			if env.ID != "" {
				h.db.Exec(`UPDATE pending_messages SET notified = 1 WHERE id = ?;`, env.ID)
			}
			payloadCallID := ""
			var payloadMap map[string]interface{}
			if json.Unmarshal(env.Payload, &payloadMap) == nil {
				if cid, ok := payloadMap["callId"].(string); ok {
					payloadCallID = cid
				}
				if t, ok := payloadMap["text"].(string); ok && t != "" {
					text = t
				} else if ct, ok := payloadMap["ciphertext"].(string); ok && ct != "" {
					text = "💬 New message"
				} else if mType, ok := payloadMap["mediaType"].(string); ok && mType != "" {
					text = "📷 " + mType
				} else if env.Type == "call_request" {
					cType := "Voice"
					if ct, ok := payloadMap["callType"].(string); ok && ct == "video" {
						cType = "Video"
					}
					text = fmt.Sprintf("📞 Incoming %s Call...", cType)
				} else if env.Type == "call_ended" {
					text = "Call ended"
				}
			}
			w.Header().Set("Content-Type", "application/json")
			json.NewEncoder(w).Encode(map[string]interface{}{
				"messages": []map[string]interface{}{
					{
						"id":        env.ID,
						"callId":    payloadCallID,
						"from":      env.From,
						"type":      env.Type,
						"text":      text,
						"timestamp": env.Timestamp,
					},
				},
			})
			return
		}
	case <-time.After(25 * time.Second):
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(map[string]interface{}{
			"messages": []interface{}{},
		})
		return
	case <-r.Context().Done():
		return
	}
}

func main() {
	db, err := initDatabase()
	if err != nil {
		log.Fatalf("Database initialization failed: %v", err)
	}
	defer db.Close()

	hub := newHub(db)
	go hub.run()

	http.HandleFunc("/api/auth/send-otp", handleAuthSendOTP(db))
	http.HandleFunc("/api/auth/verify-otp", handleAuthVerifyOTP(db))
	http.HandleFunc("/api/auth/phone-login", handleAuthPhoneLogin(db))
	http.HandleFunc("/api/auth/phone-email-callback", handlePhoneEmailCallback(db))
	http.HandleFunc("/api/auth/phone-email-token", handlePhoneEmailToken(db))
	http.HandleFunc("/api/auth/phone-email-json", handlePhoneEmailJson(db))
	http.HandleFunc("/api/auth/login", handleAuthRegisterOrLogin(db))
	http.HandleFunc("/api/auth/check", handleAuthCheckUser(db))
	http.HandleFunc("/auth/google", handleGoogleAuth(db))
	http.HandleFunc("/upload", handleUpload(db))
	http.HandleFunc("/api/profile", handleProfile(db, hub))
	http.HandleFunc("/api/presence", hub.handlePresenceCheck)
	http.HandleFunc("/api/presence/offline", hub.handlePresenceOffline)
	http.HandleFunc("/api/presence/online", hub.handlePresenceOnline)
	http.HandleFunc("/api/moments/create", hub.handleMomentCreate)
	http.HandleFunc("/api/moments/feed", hub.handleMomentsFeed)
	http.HandleFunc("/api/moments/delete", hub.handleMomentDelete)
	http.HandleFunc("/api/moments/view", hub.handleMomentView)
	http.HandleFunc("/api/moments/like", hub.handleMomentLike)
	http.HandleFunc("/api/moments/viewers", hub.handleMomentViewers)

	registerLibraRoutes(db)

	http.HandleFunc("/api/groups/create", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "POST, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
		w.Header().Set("Content-Type", "application/json")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusOK)
			return
		}
		var req struct {
			Name      string   `json:"name"`
			CreatorID string   `json:"creatorId"`
			Members   []string `json:"members"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": "Invalid JSON"})
			return
		}
		name := strings.TrimSpace(req.Name)
		creator := normalizeUserID(req.CreatorID)
		if name == "" || creator == "" {
			json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": "Name and creatorId required"})
			return
		}
		gid := fmt.Sprintf("grp_%d", time.Now().UnixNano())
		now := time.Now().UnixMilli()
		if _, err := db.Exec(`INSERT INTO groups (id, name, creator_id, created_at) VALUES (?, ?, ?, ?);`, gid, name, creator, now); err != nil {
			json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": err.Error()})
			return
		}
		seen := map[string]bool{creator: true}
		db.Exec(`INSERT INTO group_members (group_id, user_id, role, joined_at) VALUES (?, ?, 'admin', ?) ON CONFLICT(group_id, user_id) DO NOTHING;`, gid, creator, now)
		for _, m := range req.Members {
			uid := normalizeUserID(m)
			if uid != "" && !seen[uid] {
				seen[uid] = true
				db.Exec(`INSERT INTO group_members (group_id, user_id, role, joined_at) VALUES (?, ?, 'member', ?) ON CONFLICT(group_id, user_id) DO NOTHING;`, gid, uid, now)
			}
		}
		json.NewEncoder(w).Encode(map[string]any{"ok": true, "groupId": "group:" + gid, "id": gid, "name": name})
	})

	http.HandleFunc("/api/groups", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "GET, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
		w.Header().Set("Content-Type", "application/json")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusOK)
			return
		}
		uid := normalizeUserID(r.URL.Query().Get("userId"))
		if authedUid, hasAuth := authenticateRequestUser(db, r); hasAuth && authedUid != uid {
			http.Error(w, "Forbidden", http.StatusForbidden)
			return
		}
		if uid == "" {
			json.NewEncoder(w).Encode(map[string]any{"groups": []any{}})
			return
		}
		rows, err := db.Query(`SELECT g.id, g.name, g.creator_id, g.created_at FROM groups g INNER JOIN group_members gm ON g.id = gm.group_id WHERE gm.user_id = ? ORDER BY g.created_at DESC;`, uid)
		var out []map[string]any
		if err == nil {
			defer rows.Close()
			for rows.Next() {
				var id, name, creator string
				var createdAt int64
				if rows.Scan(&id, &name, &creator, &createdAt) == nil {
					var mList []string
					if mRows, mErr := db.Query(`SELECT user_id FROM group_members WHERE group_id = ?;`, id); mErr == nil {
						for mRows.Next() {
							var mid string
							if mRows.Scan(&mid) == nil {
								mList = append(mList, mid)
							}
						}
						mRows.Close()
					}
					out = append(out, map[string]any{
						"id":        "group:" + id,
						"rawId":     id,
						"name":      name,
						"creatorId": creator,
						"createdAt": createdAt,
						"members":   mList,
					})
				}
			}
		}
		if out == nil {
			out = []map[string]any{}
		}
		json.NewEncoder(w).Encode(map[string]any{"groups": out})
	})

	http.HandleFunc("/api/groups/add", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "POST, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type, Authorization")
		w.Header().Set("Content-Type", "application/json")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusOK)
			return
		}
		var req struct {
			GroupID string `json:"groupId"`
			UserID  string `json:"userId"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": "Invalid JSON"})
			return
		}
		gid := strings.TrimPrefix(strings.TrimSpace(req.GroupID), "group:")
		uid := normalizeUserID(req.UserID)
		if gid == "" || uid == "" {
			json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": "groupId and userId required"})
			return
		}
		db.Exec(`INSERT INTO group_members (group_id, user_id, role, joined_at) VALUES (?, ?, 'member', ?) ON CONFLICT(group_id, user_id) DO NOTHING;`,
			gid, uid, time.Now().UnixMilli())
		json.NewEncoder(w).Encode(map[string]any{"ok": true})
	})

	http.HandleFunc("/api/groups/leave", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "POST, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type, Authorization")
		w.Header().Set("Content-Type", "application/json")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusOK)
			return
		}
		var req struct {
			GroupID string `json:"groupId"`
			UserID  string `json:"userId"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": "Invalid JSON"})
			return
		}
		gid := strings.TrimPrefix(strings.TrimSpace(req.GroupID), "group:")
		uid := normalizeUserID(req.UserID)
		if gid != "" && uid != "" {
			db.Exec(`DELETE FROM group_members WHERE group_id = ? AND user_id = ?;`, gid, uid)
		}
		json.NewEncoder(w).Encode(map[string]any{"ok": true})
	})

	http.HandleFunc("/privacy", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		w.Write([]byte(`<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Virgo Privacy Policy</title><style>body{font-family:system-ui,-apple-system,sans-serif;max-width:760px;margin:40px auto;padding:0 20px;background:#0b0e14;color:#e6edf3;line-height:1.6}h1,h2{color:#e2b857}a{color:#e2b857}</style></head><body><h1>Virgo Messenger — Privacy Policy</h1><p>Last updated: December 2026</p><h2>1. End-to-End Encryption</h2><p>Direct text messages are end-to-end encrypted on your device using ECDH P-256 and AES-GCM before transmission. Voice and video calls use encrypted WebRTC (DTLS/SRTP).</p><h2>2. Data We Store</h2><ul><li><strong>Account &amp; Profile:</strong> Your phone number/email, display name, bio, and avatar URL.</li><li><strong>Offline Queue:</strong> Undelivered messages are queued temporarily until delivered to your device.</li><li><strong>Media &amp; Backups:</strong> Uploaded files and optional AES-256 encrypted cloud backups are stored in private cloud storage accessible only through Virgo.</li></ul><h2>3. Data Sharing</h2><p>We never sell your personal data or message history to third parties.</p></body></html>`))
	})

	http.HandleFunc("/terms", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		w.Write([]byte(`<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Virgo Terms of Service</title><style>body{font-family:system-ui,-apple-system,sans-serif;max-width:760px;margin:40px auto;padding:0 20px;background:#0b0e14;color:#e6edf3;line-height:1.6}h1,h2{color:#e2b857}</style></head><body><h1>Virgo Messenger — Terms of Service</h1><p>By using Virgo Messenger, you agree to use the service lawfully and respect the privacy and rights of other users. Do not use Virgo for spam, abuse, or illegal content. You are responsible for keeping your device and backup passphrase secure.</p></body></html>`))
	})

	http.HandleFunc("/api/backup", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
		w.Header().Set("Content-Type", "application/json")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusOK)
			return
		}
		if r.Method == http.MethodPost {
			var req struct {
				UserID       string `json:"userId"`
				BackupData   string `json:"backupData"`
				MessageCount int    `json:"messageCount"`
			}
			if err := json.NewDecoder(io.LimitReader(r.Body, 25<<20)).Decode(&req); err != nil {
				json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": "Invalid JSON"})
				return
			}
			uid := normalizeUserID(req.UserID)
			if uid == "" || strings.TrimSpace(req.BackupData) == "" {
				json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": "userId and backupData required"})
				return
			}
			storageID := "backup_" + uid + ".virgo"
			data := []byte(req.BackupData)
			if _, ok := uploadToSupabaseStorage(storageID, "application/octet-stream", data); !ok {
				_ = os.MkdirAll("./uploads", 0755)
				_ = os.WriteFile(filepath.Join("./uploads", storageID), data, 0644)
			}
			now := time.Now().UnixMilli()
			db.Exec(`INSERT INTO user_backups (user_id, storage_id, message_count, updated_at) VALUES (?, ?, ?, ?)
			         ON CONFLICT(user_id) DO UPDATE SET storage_id = excluded.storage_id, message_count = excluded.message_count, updated_at = excluded.updated_at;`,
				uid, storageID, req.MessageCount, now)
			json.NewEncoder(w).Encode(map[string]any{"ok": true, "updatedAt": now, "messageCount": req.MessageCount})
			return
		}
		uid := normalizeUserID(r.URL.Query().Get("userId"))
		if authedUid, hasAuth := authenticateRequestUser(db, r); hasAuth && authedUid != uid {
			http.Error(w, "Forbidden", http.StatusForbidden)
			return
		}
		if uid == "" {
			json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": "userId required"})
			return
		}
		var storageID string
		var msgCount int
		var updatedAt int64
		if err := db.QueryRow(`SELECT storage_id, message_count, updated_at FROM user_backups WHERE user_id = ?;`, uid).Scan(&storageID, &msgCount, &updatedAt); err != nil {
			json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": "No cloud backup found"})
			return
		}
		if r.URL.Query().Get("meta") == "1" {
			json.NewEncoder(w).Encode(map[string]any{"ok": true, "messageCount": msgCount, "updatedAt": updatedAt})
			return
		}
		data, ok := fetchBytesFromSupabaseStorage(storageID)
		if !ok {
			if diskBytes, err := os.ReadFile(filepath.Join("./uploads", storageID)); err == nil {
				data = diskBytes
				ok = true
			}
		}
		if !ok {
			json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": "Backup file missing"})
			return
		}
		json.NewEncoder(w).Encode(map[string]any{"ok": true, "backupData": string(data), "messageCount": msgCount, "updatedAt": updatedAt})
	})

	http.HandleFunc("/api/version", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "GET, OPTIONS")
		w.Header().Set("Content-Type", "application/json")
		if r.Method == "OPTIONS" {
			w.WriteHeader(http.StatusOK)
			return
		}
		w.Write([]byte(fmt.Sprintf(`{"version":"%s"}`, serverBuildTime)))
	})

	http.HandleFunc("/api/gifs", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "GET, OPTIONS")
		w.Header().Set("Content-Type", "application/json")
		if r.Method == "OPTIONS" {
			w.WriteHeader(http.StatusOK)
			return
		}
		q := strings.TrimSpace(strings.ToLower(r.URL.Query().Get("q")))
		if q == "" {
			q = "trending"
		}
		slugRe := regexp.MustCompile(`[^a-z0-9]+`)
		slug := strings.Trim(slugRe.ReplaceAllString(q, "-"), "-")
		if slug == "" {
			slug = "trending"
		}
		targetURL := fmt.Sprintf("https://tenor.com/search/%s-gifs", slug)
		client := &http.Client{Timeout: 8 * time.Second}
		req, _ := http.NewRequest("GET", targetURL, nil)
		req.Header.Set("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
		var gifs []string
		seen := map[string]bool{}
		if resp, err := client.Do(req); err == nil {
			defer resp.Body.Close()
			if body, err := io.ReadAll(io.LimitReader(resp.Body, 1024*1024)); err == nil {
				gifRe := regexp.MustCompile(`https://media\d*\.tenor\.com/[^"'\s<>\\]+\.gif`)
				for _, match := range gifRe.FindAllString(string(body), -1) {
					if !seen[match] {
						seen[match] = true
						gifs = append(gifs, match)
						if len(gifs) >= 24 {
							break
						}
					}
				}
			}
		}
		if len(gifs) == 0 {
			gifs = []string{
				"https://media1.tenor.com/m/gotOLnyvy4YAAAAC/bubu-dancing-dance.gif",
				"https://media.tenor.com/qsvu86PKZksAAAAM/happy-baby.gif",
				"https://media.tenor.com/AIOybpaSLJ8AAAAM/excited-exciting.gif",
			}
		}
		json.NewEncoder(w).Encode(map[string]any{"gifs": gifs})
	})

	http.HandleFunc("/api/ice", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "GET, OPTIONS")
		w.Header().Set("Content-Type", "application/json")
		if r.Method == "OPTIONS" {
			w.WriteHeader(http.StatusOK)
			return
		}
		servers := []map[string]any{
			{"urls": "stun:stun.l.google.com:19302"},
			{"urls": "stun:stun1.l.google.com:19302"},
			{"urls": "turn:openrelay.metered.ca:80", "username": "openrelayproject", "credential": "openrelayproject"},
			{"urls": "turn:openrelay.metered.ca:443", "username": "openrelayproject", "credential": "openrelayproject"},
			{"urls": "turn:openrelay.metered.ca:443?transport=tcp", "username": "openrelayproject", "credential": "openrelayproject"},
		}
		if turnURL := strings.TrimSpace(os.Getenv("TURN_URL")); turnURL != "" {
			servers = append(servers, map[string]any{
				"urls":       turnURL,
				"username":   os.Getenv("TURN_USER"),
				"credential": os.Getenv("TURN_PASS"),
			})
		}
		json.NewEncoder(w).Encode(map[string]any{"iceServers": servers})
	})

	http.HandleFunc("/api/push/subscribe", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type, Authorization, ngrok-skip-browser-warning")

		if r.Method == "OPTIONS" {
			w.WriteHeader(http.StatusOK)
			return
		}
		if r.Method != http.MethodPost {
			http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
			return
		}

		var req struct {
			UserID       string          `json:"userId"`
			Subscription json.RawMessage `json:"subscription"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			http.Error(w, err.Error(), http.StatusBadRequest)
			return
		}

		target := strings.ToLower(strings.TrimSpace(req.UserID))
		_, err := db.Exec(`INSERT INTO push_subscriptions (user_id, subscription) VALUES (?, ?) ON CONFLICT(user_id) DO UPDATE SET subscription = excluded.subscription;`, target, string(req.Subscription))
		if err != nil {
			log.Printf("Failed to save push subscription: %v", err)
			http.Error(w, err.Error(), http.StatusInternalServerError)
			return
		}

		log.Printf("📲 Saved push subscription for %s", target)
		w.WriteHeader(http.StatusOK)
	})

	http.HandleFunc("/api/notifications/poll", hub.handleNotificationPoll)
	http.HandleFunc("/api/fcm/register", func(w http.ResponseWriter, r *http.Request) {
		handleFCMRegister(db.DB, w, r)
	})
	http.HandleFunc("/api/fcm/unregister", func(w http.ResponseWriter, r *http.Request) {
		handleFCMUnregister(db.DB, w, r)
	})
	http.HandleFunc("/api/messages/pull", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "GET, OPTIONS")
		w.Header().Set("Content-Type", "application/json")
		if r.Method == "OPTIONS" {
			w.WriteHeader(http.StatusOK)
			return
		}
		userId := normalizeUserID(r.URL.Query().Get("userId"))
		if userId == "" {
			http.Error(w, "userId required", http.StatusBadRequest)
			return
		}
		clientTag := strings.ToLower(strings.TrimSpace(r.URL.Query().Get("client")))
		tagCol := "delivered_web"
		if clientTag == "android" {
			tagCol = "delivered_android"
		}
		query := fmt.Sprintf(`SELECT id, payload FROM pending_messages WHERE (recipient_id = ? OR recipient_id = ? OR recipient_id = ? OR recipient_id = ?) AND COALESCE(%s, 0) = 0 ORDER BY timestamp ASC;`, tagCol)
		hub.mutex.Lock()
		rows, err := db.Query(query, userId, normalizeUserID(userId), "+91"+userId, "91"+userId)
		var ids []string
		var payloads []string
		if err == nil {
			for rows.Next() {
				var id, payload string
				if rows.Scan(&id, &payload) == nil {
					ids = append(ids, id)
					payloads = append(payloads, payload)
				}
			}
			rows.Close()
			for _, id := range ids {
				db.Exec(fmt.Sprintf(`UPDATE pending_messages SET %s = 1 WHERE id = ?;`, tagCol), id)
				db.Exec(`DELETE FROM pending_messages WHERE id = ? AND COALESCE(delivered_android, 0) = 1 AND COALESCE(delivered_web, 0) = 1;`, id)
			}
		}
		hub.mutex.Unlock()
		if payloads == nil {
			payloads = []string{}
		}
		json.NewEncoder(w).Encode(map[string]any{"messages": payloads})
	})

	http.HandleFunc("/api/fcm/status", func(w http.ResponseWriter, r *http.Request) {
		handleFCMStatus(db.DB, w, r)
	})

	uploadsHandler := http.StripPrefix("/uploads/", http.FileServer(http.Dir("./uploads")))
	http.HandleFunc("/uploads/", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "*")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusOK)
			return
		}
		fileID := strings.TrimPrefix(r.URL.Path, "/uploads/")
		if fileID != "" && !strings.Contains(fileID, "/") && !strings.Contains(fileID, "..") {
			diskPath := filepath.Join("./uploads", fileID)
			if _, statErr := os.Stat(diskPath); os.IsNotExist(statErr) {
				if serveFromSupabaseStorage(w, fileID) {
					return
				}
				if db != nil {
					var fname, mime string
					var data []byte
					if qErr := db.QueryRow(`SELECT file_name, mime_type, data FROM uploaded_files WHERE id = ?`, fileID).Scan(&fname, &mime, &data); qErr == nil && len(data) > 0 {
						_ = os.MkdirAll("./uploads", 0755)
						_ = os.WriteFile(diskPath, data, 0644)
						if mime != "" {
							w.Header().Set("Content-Type", mime)
						}
						w.Header().Set("Cache-Control", "public, max-age=31536000")
						w.Write(data)
						return
					}
				}
			}
		}
		uploadsHandler.ServeHTTP(w, r)
	})

	fileServer := http.FileServer(http.Dir("."))
	http.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		if r.URL.Path == "/virgo.apk" || r.URL.Path == "/download/apk" {
			if _, err := os.Stat("virgo.apk"); err == nil {
				w.Header().Set("Content-Type", "application/vnd.android.package-archive")
				w.Header().Set("Content-Disposition", "attachment; filename=\"virgo.apk\"")
				http.ServeFile(w, r, "virgo.apk")
			} else {
				http.Redirect(w, r, "https://github.com/rhn4445-beep/virgo-chat/raw/main/virgo.apk", http.StatusFound)
			}
			return
		}
		if r.URL.Path == "/" || r.URL.Path == "/index.html" || r.URL.Path == "/sw.js" {
			w.Header().Set("Cache-Control", "no-cache, no-store, must-revalidate")
			w.Header().Set("Pragma", "no-cache")
			w.Header().Set("Expires", "0")
			if r.URL.Path == "/sw.js" {
				http.ServeFile(w, r, "sw.js")
				return
			}
			http.ServeFile(w, r, "index.html")
			return
		}
		fileServer.ServeHTTP(w, r)
	})

	http.HandleFunc("/ws", func(w http.ResponseWriter, r *http.Request) {
		userId := normalizeUserID(r.URL.Query().Get("userId"))
		if userId == "" {
			userId = normalizeUserID(r.URL.Query().Get("user"))
		}
		if userId == "" {
			log.Println("❌ WebSocket rejected: missing userId/user query param")
			http.Error(w, "userId required", http.StatusBadRequest)
			return
		}

		token := strings.TrimSpace(r.URL.Query().Get("token"))

		var hasAuthRows int
		db.QueryRow(`SELECT COUNT(1) FROM user_tokens WHERE user_id = ?;`, userId).Scan(&hasAuthRows)
		if hasAuthRows > 0 {
			var validCount int
			db.QueryRow(`SELECT COUNT(1) FROM session_tokens WHERE user_id = ? AND token = ?;`, userId, token).Scan(&validCount)
			if validCount == 0 {
				var expectedToken string
				db.QueryRow(`SELECT token FROM user_tokens WHERE user_id = ?;`, userId).Scan(&expectedToken)
				if expectedToken == "" || token == "" || token != expectedToken {
					log.Printf("❌ WebSocket rejected: unauthorized token for %s", userId)
					http.Error(w, "Unauthorized: valid session token required", http.StatusUnauthorized)
					return
				}
			}
			log.Printf("🔒 WebSocket verified token accepted for: %s", userId)
		}

		conn, err := upgrader.Upgrade(w, r, nil)
		if err != nil {
			log.Printf("Upgrade error: %v", err)
			return
		}

		clientTag := strings.ToLower(strings.TrimSpace(r.URL.Query().Get("client")))
		if clientTag != "android" {
			clientTag = "web"
		}
		client := &Client{ID: userId, ClientTag: clientTag, Conn: conn, Send: make(chan []byte, 256)}
		hub.register <- client

		verEnv, _ := json.Marshal(Envelope{
			ID:        fmt.Sprintf("ver-%d", time.Now().UnixMilli()),
			From:      "server",
			To:        userId,
			Type:      "app_version",
			Payload:   json.RawMessage(fmt.Sprintf(`{"version":"%s"}`, serverBuildTime)),
			Timestamp: time.Now().UnixMilli(),
		})
		select {
		case client.Send <- verEnv:
		default:
		}

		go client.writePump()
		go client.readPump(hub)
	})

	// Automatic 24/7 Keep-Alive for Render and Cloud Hosting
	extURL := os.Getenv("RENDER_EXTERNAL_URL")
	if extURL == "" {
		extURL = os.Getenv("KEEP_ALIVE_URL")
	}
	if extURL != "" {
		log.Printf("24/7 Cloud keep-alive active for: %s", extURL)
		go func() {
			ticker := time.NewTicker(10 * time.Minute)
			for range ticker.C {
				resp, err := http.Get(extURL + "/")
				if err == nil {
					resp.Body.Close()
					log.Printf("Keep-alive ping sent to %s", extURL)
				}
			}
		}()
	}

	port := os.Getenv("PORT")
	if port == "" {
		port = "8080"
	}
	log.Printf("Virgo Gateway server listening on port :%s", port)
	if err := http.ListenAndServe(":"+port, nil); err != nil {
		log.Fatalf("Server failed: %v", err)
	}
}

func (h *Hub) setPeerOfflineExplicit(userID string) {
	norm := normalizeUserID(userID)
	if norm == "" {
		return
	}
	now := time.Now().UnixMilli()

	h.mutex.Lock()
	h.lastSeen[norm] = now
	h.lastSeen[userID] = now
	h.persistPresenceDB(norm, now, false)
	h.persistPresenceDB(userID, now, false)

	targetPrefix := userID
	if strings.Contains(userID, "@") {
		targetPrefix = strings.Split(userID, "@")[0]
	}

	// 1. Close all active websocket connections for this user and any email/prefix aliases
	matchedClients := h.findClients(userID)
	for _, c := range matchedClients {
		go func(conn *websocket.Conn) {
			_ = conn.Close()
		}(c.Conn)
	}

	// 2. Remove all matching keys from clients map
	var keysToDelete []string
	for id := range h.clients {
		normID := normalizeUserID(id)
		idPrefix := id
		if strings.Contains(id, "@") {
			idPrefix = strings.Split(id, "@")[0]
		}
		if id == userID || id == norm || normID == norm ||
			(idPrefix != "" && idPrefix == targetPrefix) ||
			(idPrefix != "" && idPrefix == norm) ||
			(targetPrefix != "" && targetPrefix == normID) {
			keysToDelete = append(keysToDelete, id)
		}
	}
	for _, k := range keysToDelete {
		delete(h.clients, k)
		h.lastSeen[k] = now
		h.persistPresenceDB(k, now, false)
	}

	offlinePayload, _ := json.Marshal(map[string]interface{}{
		"status":    "offline",
		"last_seen": now,
	})
	offlineEnv, _ := json.Marshal(Envelope{
		ID:        fmt.Sprintf("pres-%d", now),
		From:      norm,
		Type:      "presence",
		Payload:   offlinePayload,
		Timestamp: now,
	})

	for _, peers := range h.clients {
		for peer := range peers {
			select {
			case peer.Send <- offlineEnv:
			default:
			}
		}
	}
	h.mutex.Unlock()

	log.Printf("⚡ Instant offline broadcast for user: %s (aliases closed: %v) at %d", norm, keysToDelete, now)
}

func (h *Hub) handlePresenceOffline(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.Header().Set("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
	w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
	if r.Method == "OPTIONS" {
		w.WriteHeader(http.StatusOK)
		return
	}

	userId := normalizeUserID(r.URL.Query().Get("userId"))
	if userId == "" {
		userId = normalizeUserID(r.URL.Query().Get("user"))
	}
	if userId == "" {
		w.WriteHeader(http.StatusBadRequest)
		return
	}

	h.setPeerOfflineExplicit(userId)
	w.WriteHeader(http.StatusOK)
}

func (h *Hub) handlePresenceOnline(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.Header().Set("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
	w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
	if r.Method == "OPTIONS" {
		w.WriteHeader(http.StatusOK)
		return
	}

	userId := normalizeUserID(r.URL.Query().Get("userId"))
	if userId == "" {
		userId = normalizeUserID(r.URL.Query().Get("user"))
	}
	if userId == "" {
		w.WriteHeader(http.StatusBadRequest)
		return
	}

	norm := normalizeUserID(userId)
	now := time.Now().UnixMilli()

	h.mutex.Lock()
	h.lastSeen[norm] = now
	h.lastSeen[userId] = now
	h.persistPresenceDB(norm, now, true)
	h.persistPresenceDB(userId, now, true)

	onlinePayload, _ := json.Marshal(map[string]interface{}{
		"status":    "online",
		"last_seen": now,
	})
	onlineEnv, _ := json.Marshal(Envelope{
		ID:        fmt.Sprintf("pres-%d", now),
		From:      norm,
		Type:      "presence",
		Payload:   onlinePayload,
		Timestamp: now,
	})

	for _, peers := range h.clients {
		for peer := range peers {
			select {
			case peer.Send <- onlineEnv:
			default:
			}
		}
	}
	h.mutex.Unlock()

	w.WriteHeader(http.StatusOK)
}

func (h *Hub) handlePresenceCheck(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.Header().Set("Access-Control-Allow-Methods", "GET, OPTIONS")
	w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
	if r.Method == "OPTIONS" {
		w.WriteHeader(http.StatusOK)
		return
	}

	usersParam := r.URL.Query().Get("users")
	userParam := r.URL.Query().Get("userId")
	if userParam == "" {
		userParam = r.URL.Query().Get("user")
	}

	w.Header().Set("Content-Type", "application/json")

	if usersParam != "" {
		userList := strings.Split(usersParam, ",")
		res := make(map[string]map[string]interface{})
		h.mutex.Lock()
		for _, u := range userList {
			norm := normalizeUserID(u)
			if norm == "" {
				continue
			}
			isOnline := h.findClient(norm) != nil
			status := "offline"
			if isOnline {
				status = "online"
			}
			ts := h.lastSeen[norm]
			if ts == 0 {
				ts = h.getUserLastSeenLocked(norm)
			}
			res[norm] = map[string]interface{}{
				"status":    status,
				"last_seen": ts,
			}
		}
		h.mutex.Unlock()

		json.NewEncoder(w).Encode(map[string]interface{}{
			"users": res,
		})
		return
	}

	if userParam == "" {
		http.Error(w, `{"error":"missing userId or users param"}`, http.StatusBadRequest)
		return
	}

	norm := normalizeUserID(userParam)
	h.mutex.Lock()
	isOnline := h.findClient(norm) != nil
	ts := h.getUserLastSeenLocked(norm)
	h.mutex.Unlock()

	status := "offline"
	if isOnline {
		status = "online"
		if ts == 0 {
			ts = time.Now().UnixMilli()
		}
	}

	json.NewEncoder(w).Encode(map[string]interface{}{
		"userId":    norm,
		"status":    status,
		"last_seen": ts,
	})
}

func (h *Hub) handleMomentCreate(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.Header().Set("Access-Control-Allow-Methods", "POST, OPTIONS")
	w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
	if r.Method == "OPTIONS" {
		w.WriteHeader(http.StatusOK)
		return
	}
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}

	var req struct {
		UserID    string `json:"userId"`
		MediaURL  string `json:"mediaUrl"`
		MediaType string `json:"mediaType"` // photo, video, text
		Caption   string `json:"caption"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON: "+err.Error(), http.StatusBadRequest)
		return
	}

	norm := normalizeUserID(req.UserID)
	if norm == "" {
		http.Error(w, "Missing userId", http.StatusBadRequest)
		return
	}
	if req.MediaURL == "" {
		http.Error(w, "Missing mediaUrl", http.StatusBadRequest)
		return
	}
	mediaType := strings.ToLower(strings.TrimSpace(req.MediaType))
	if mediaType == "" {
		mediaType = "photo"
	}

	now := time.Now().UnixMilli()
	expiresAt := now + (24 * 60 * 60 * 1000) // 24 hours
	momentID := fmt.Sprintf("moment-%d-%d", now, time.Now().UnixNano()%100000)

	_, err := h.db.Exec(`
		INSERT INTO moments (id, user_id, media_url, media_type, caption, created_at, expires_at)
		VALUES (?, ?, ?, ?, ?, ?, ?);
	`, momentID, norm, req.MediaURL, mediaType, req.Caption, now, expiresAt)
	if err != nil {
		log.Printf("❌ Failed to create moment: %v", err)
		http.Error(w, "Database error: "+err.Error(), http.StatusInternalServerError)
		return
	}

	// Fetch author's profile
	var displayName, avatarURL string
	_ = h.db.QueryRow(`SELECT display_name, avatar_url FROM profiles WHERE user_id = ?`, norm).Scan(&displayName, &avatarURL)
	if displayName == "" {
		displayName = norm
	}

	momentPayload, _ := json.Marshal(map[string]interface{}{
		"id":          momentID,
		"userId":      norm,
		"displayName": displayName,
		"avatarUrl":   avatarURL,
		"mediaUrl":    req.MediaURL,
		"mediaType":   mediaType,
		"caption":     req.Caption,
		"createdAt":   now,
		"expiresAt":   expiresAt,
	})

	momentEnv, _ := json.Marshal(Envelope{
		ID:        fmt.Sprintf("env-%s", momentID),
		From:      norm,
		To:        "all",
		Type:      "moment_new",
		Payload:   momentPayload,
		Timestamp: now,
	})

	// Broadcast to all active WebSocket clients so their story ring glows in real time!
	h.mutex.Lock()
	for _, clientSet := range h.clients {
		for peer := range clientSet {
			select {
			case peer.Send <- momentEnv:
			default:
			}
		}
	}
	h.mutex.Unlock()

	log.Printf("✨ New 24-hour Moment posted by %s: id=%s (%s)", norm, momentID, mediaType)

	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(http.StatusOK)
	w.Write(momentPayload)
}

func (h *Hub) handleMomentsFeed(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.Header().Set("Access-Control-Allow-Methods", "GET, OPTIONS")
	w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
	if r.Method == "OPTIONS" {
		w.WriteHeader(http.StatusOK)
		return
	}

	now := time.Now().UnixMilli()
	requestUser := normalizeUserID(r.URL.Query().Get("userId"))
	prefix := requestUser
	if strings.Contains(requestUser, "@") {
		prefix = strings.Split(requestUser, "@")[0]
	}

	// Clean up expired moments and orphaned views
	go func() {
		if h.db != nil {
			_, _ = h.db.Exec(`DELETE FROM moments WHERE expires_at <= ?`, now)
			_, _ = h.db.Exec(`DELETE FROM moment_views WHERE moment_id NOT IN (SELECT id FROM moments);`)
		}
	}()

	rows, err := h.db.Query(`
		SELECT m.id, m.user_id, m.media_url, m.media_type, m.caption, m.created_at, m.expires_at,
		       COALESCE(p.display_name, m.user_id) as display_name,
		       COALESCE(p.avatar_url, '') as avatar_url,
		       COUNT(DISTINCT v.viewer_id) as views_count,
		       COALESCE(SUM(CASE WHEN v.liked = 1 THEN 1 ELSE 0 END), 0) as likes_count,
		       COALESCE(SUM(CASE WHEN (v.viewer_id = ? OR v.viewer_id = ? OR v.viewer_id LIKE ?) AND v.liked = 1 THEN 1 ELSE 0 END), 0) as user_liked
		FROM moments m
		LEFT JOIN profiles p ON p.user_id = m.user_id
		LEFT JOIN moment_views v ON v.moment_id = m.id
		WHERE m.expires_at > ?
		GROUP BY m.id
		ORDER BY m.created_at ASC;
	`, requestUser, prefix, prefix+"@%", now)
	if err != nil {
		log.Printf("❌ Failed querying moments feed: %v", err)
		http.Error(w, "Database error", http.StatusInternalServerError)
		return
	}
	defer rows.Close()

	type MomentItem struct {
		ID         string `json:"id"`
		MediaURL   string `json:"mediaUrl"`
		MediaType  string `json:"mediaType"`
		Caption    string `json:"caption"`
		CreatedAt  int64  `json:"createdAt"`
		ExpiresAt  int64  `json:"expiresAt"`
		ViewsCount int    `json:"viewsCount"`
		LikesCount int    `json:"likesCount"`
		HasLiked   bool   `json:"hasLiked"`
	}

	type UserMoments struct {
		UserID      string       `json:"userId"`
		DisplayName string       `json:"displayName"`
		AvatarURL   string       `json:"avatarUrl"`
		LatestTime  int64        `json:"latestTime"`
		Items       []MomentItem `json:"items"`
	}

	userMap := make(map[string]*UserMoments)
	var orderedUserIDs []string

	for rows.Next() {
		var id, uid, mediaUrl, mediaType string
		var caption sql.NullString
		var createdAt, expiresAt int64
		var dispName, avatarUrl string
		var viewsCount, likesCount, userLiked int
		if err := rows.Scan(&id, &uid, &mediaUrl, &mediaType, &caption, &createdAt, &expiresAt, &dispName, &avatarUrl, &viewsCount, &likesCount, &userLiked); err != nil {
			continue
		}

		item := MomentItem{
			ID:         id,
			MediaURL:   mediaUrl,
			MediaType:  mediaType,
			Caption:    caption.String,
			CreatedAt:  createdAt,
			ExpiresAt:  expiresAt,
			ViewsCount: viewsCount,
			LikesCount: likesCount,
			HasLiked:   (userLiked > 0),
		}

		if uMoments, exists := userMap[uid]; exists {
			uMoments.Items = append(uMoments.Items, item)
			if createdAt > uMoments.LatestTime {
				uMoments.LatestTime = createdAt
			}
		} else {
			uMoments = &UserMoments{
				UserID:      uid,
				DisplayName: dispName,
				AvatarURL:   avatarUrl,
				LatestTime:  createdAt,
				Items:       []MomentItem{item},
			}
			userMap[uid] = uMoments
			orderedUserIDs = append(orderedUserIDs, uid)
		}
	}

	// Sort users by latest moment time descending
	sort.Slice(orderedUserIDs, func(i, j int) bool {
		return userMap[orderedUserIDs[i]].LatestTime > userMap[orderedUserIDs[j]].LatestTime
	})

	var feedList []*UserMoments
	for _, uid := range orderedUserIDs {
		feedList = append(feedList, userMap[uid])
	}
	if feedList == nil {
		feedList = []*UserMoments{}
	}

	w.Header().Set("Content-Type", "application/json")
	json.NewEncoder(w).Encode(map[string]interface{}{
		"moments": feedList,
	})
}

func (h *Hub) handleMomentDelete(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.Header().Set("Access-Control-Allow-Methods", "POST, OPTIONS")
	w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
	if r.Method == "OPTIONS" {
		w.WriteHeader(http.StatusOK)
		return
	}

	var req struct {
		ID     string `json:"id"`
		UserID string `json:"userId"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		req.ID = r.URL.Query().Get("id")
		req.UserID = r.URL.Query().Get("userId")
	}

	norm := normalizeUserID(req.UserID)
	if req.ID == "" || norm == "" {
		http.Error(w, "Missing id or userId", http.StatusBadRequest)
		return
	}

	targetPrefix := norm
	if strings.Contains(norm, "@") {
		targetPrefix = strings.Split(norm, "@")[0]
	}

	res, err := h.db.Exec(`
		DELETE FROM moments 
		WHERE id = ? AND (user_id = ? OR user_id = ? OR user_id LIKE ?);
	`, req.ID, norm, targetPrefix, targetPrefix+"@%")
	if err != nil {
		http.Error(w, "Database error: "+err.Error(), http.StatusInternalServerError)
		return
	}

	rowsAffected, _ := res.RowsAffected()
	if rowsAffected > 0 {
		_, _ = h.db.Exec(`DELETE FROM moment_views WHERE moment_id = ?`, req.ID)

		deletePayload, _ := json.Marshal(map[string]interface{}{
			"id":     req.ID,
			"userId": norm,
		})
		delEnv, _ := json.Marshal(Envelope{
			ID:        fmt.Sprintf("del-%s", req.ID),
			From:      norm,
			To:        "all",
			Type:      "moment_deleted",
			Payload:   deletePayload,
			Timestamp: time.Now().UnixMilli(),
		})
		h.mutex.Lock()
		for _, clientSet := range h.clients {
			for peer := range clientSet {
				select {
				case peer.Send <- delEnv:
				default:
				}
			}
		}
		h.mutex.Unlock()
		log.Printf("🗑️ Moment deleted: %s by %s", req.ID, norm)
	}

	w.Header().Set("Content-Type", "application/json")
	w.Write([]byte(`{"status":"ok"}`))
}

func (h *Hub) handleMomentView(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.Header().Set("Access-Control-Allow-Methods", "POST, OPTIONS")
	w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
	if r.Method == "OPTIONS" {
		w.WriteHeader(http.StatusOK)
		return
	}
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}

	var req struct {
		MomentID string `json:"momentId"`
		ViewerID string `json:"viewerId"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON", http.StatusBadRequest)
		return
	}

	normViewer := normalizeUserID(req.ViewerID)
	if req.MomentID == "" || normViewer == "" {
		http.Error(w, "Missing momentId or viewerId", http.StatusBadRequest)
		return
	}

	var authorID string
	err := h.db.QueryRow(`SELECT user_id FROM moments WHERE id = ?`, req.MomentID).Scan(&authorID)
	if err != nil {
		http.Error(w, "Moment not found", http.StatusNotFound)
		return
	}

	viewerPrefix := normViewer
	if strings.Contains(normViewer, "@") {
		viewerPrefix = strings.Split(normViewer, "@")[0]
	}
	authorPrefix := authorID
	if strings.Contains(authorID, "@") {
		authorPrefix = strings.Split(authorID, "@")[0]
	}

	// Do not record views for author viewing their own moments
	if viewerPrefix == authorPrefix {
		w.Header().Set("Content-Type", "application/json")
		w.Write([]byte(`{"status":"ignored_author"}`))
		return
	}

	now := time.Now().UnixMilli()
	_, err = h.db.Exec(`
		INSERT INTO moment_views (moment_id, viewer_id, viewed_at, liked)
		VALUES (?, ?, ?, 0)
		ON CONFLICT(moment_id, viewer_id) DO UPDATE SET viewed_at = excluded.viewed_at;
	`, req.MomentID, normViewer, now)
	if err != nil {
		http.Error(w, "Database error: "+err.Error(), http.StatusInternalServerError)
		return
	}

	w.Header().Set("Content-Type", "application/json")
	w.Write([]byte(`{"status":"ok"}`))
}

func (h *Hub) handleMomentLike(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.Header().Set("Access-Control-Allow-Methods", "POST, OPTIONS")
	w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
	if r.Method == "OPTIONS" {
		w.WriteHeader(http.StatusOK)
		return
	}
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}

	var req struct {
		MomentID string `json:"momentId"`
		UserID   string `json:"userId"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON", http.StatusBadRequest)
		return
	}

	normUser := normalizeUserID(req.UserID)
	if req.MomentID == "" || normUser == "" {
		http.Error(w, "Missing momentId or userId", http.StatusBadRequest)
		return
	}

	var authorID string
	err := h.db.QueryRow(`SELECT user_id FROM moments WHERE id = ?`, req.MomentID).Scan(&authorID)
	if err != nil {
		http.Error(w, "Moment not found", http.StatusNotFound)
		return
	}

	now := time.Now().UnixMilli()
	var currentLiked int
	err = h.db.QueryRow(`SELECT liked FROM moment_views WHERE moment_id = ? AND viewer_id = ?`, req.MomentID, normUser).Scan(&currentLiked)
	newLiked := 1
	if err == nil && currentLiked == 1 {
		newLiked = 0
	}

	_, err = h.db.Exec(`
		INSERT INTO moment_views (moment_id, viewer_id, viewed_at, liked)
		VALUES (?, ?, ?, ?)
		ON CONFLICT(moment_id, viewer_id) DO UPDATE SET liked = excluded.liked, viewed_at = excluded.viewed_at;
	`, req.MomentID, normUser, now, newLiked)
	if err != nil {
		http.Error(w, "Database error: "+err.Error(), http.StatusInternalServerError)
		return
	}

	var totalLikes int
	_ = h.db.QueryRow(`SELECT COUNT(*) FROM moment_views WHERE moment_id = ? AND liked = 1`, req.MomentID).Scan(&totalLikes)

	var viewerName string
	_ = h.db.QueryRow(`SELECT display_name FROM profiles WHERE user_id = ?`, normUser).Scan(&viewerName)
	if viewerName == "" {
		viewerName = normUser
	}

	if newLiked == 1 {
		likePayload, _ := json.Marshal(map[string]interface{}{
			"momentId":   req.MomentID,
			"from":       normUser,
			"fromName":   viewerName,
			"to":         authorID,
			"liked":      true,
			"totalLikes": totalLikes,
			"timestamp":  now,
		})
		likeEnv, _ := json.Marshal(Envelope{
			ID:        fmt.Sprintf("like-%s-%d", req.MomentID, now),
			From:      normUser,
			To:        authorID,
			Type:      "moment_like",
			Payload:   likePayload,
			Timestamp: now,
		})
		h.mutex.Lock()
		authorPrefix := authorID
		if strings.Contains(authorID, "@") {
			authorPrefix = strings.Split(authorID, "@")[0]
		}
		for peerUser, clientSet := range h.clients {
			peerPrefix := peerUser
			if strings.Contains(peerUser, "@") {
				peerPrefix = strings.Split(peerUser, "@")[0]
			}
			if peerPrefix == authorPrefix {
				for peer := range clientSet {
					select {
					case peer.Send <- likeEnv:
					default:
					}
				}
			}
		}
		h.mutex.Unlock()
		log.Printf("❤️ Moment %s liked by %s (author: %s)", req.MomentID, normUser, authorID)
	}

	w.Header().Set("Content-Type", "application/json")
	json.NewEncoder(w).Encode(map[string]interface{}{
		"status":     "ok",
		"liked":      newLiked == 1,
		"totalLikes": totalLikes,
	})
}

func (h *Hub) handleMomentViewers(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.Header().Set("Access-Control-Allow-Methods", "GET, OPTIONS")
	w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
	if r.Method == "OPTIONS" {
		w.WriteHeader(http.StatusOK)
		return
	}

	momentID := r.URL.Query().Get("momentId")
	if momentID == "" {
		http.Error(w, "Missing momentId", http.StatusBadRequest)
		return
	}

	rows, err := h.db.Query(`
		SELECT v.viewer_id, v.viewed_at, v.liked,
		       COALESCE(p.display_name, v.viewer_id) as display_name,
		       COALESCE(p.avatar_url, '') as avatar_url
		FROM moment_views v
		LEFT JOIN profiles p ON p.user_id = v.viewer_id
		WHERE v.moment_id = ?
		ORDER BY v.viewed_at DESC;
	`, momentID)
	if err != nil {
		log.Printf("❌ Failed querying moment viewers: %v", err)
		http.Error(w, "Database error", http.StatusInternalServerError)
		return
	}
	defer rows.Close()

	type ViewerItem struct {
		UserID      string `json:"userId"`
		DisplayName string `json:"displayName"`
		AvatarURL   string `json:"avatarUrl"`
		ViewedAt    int64  `json:"viewedAt"`
		Liked       bool   `json:"liked"`
	}

	viewers := []ViewerItem{}
	likesCount := 0
	for rows.Next() {
		var vid string
		var vat int64
		var likedInt int
		var dname, aurl string
		if err := rows.Scan(&vid, &vat, &likedInt, &dname, &aurl); err != nil {
			continue
		}
		isLiked := (likedInt == 1)
		if isLiked {
			likesCount++
		}
		viewers = append(viewers, ViewerItem{
			UserID:      vid,
			DisplayName: dname,
			AvatarURL:   aurl,
			ViewedAt:    vat,
			Liked:       isLiked,
		})
	}

	w.Header().Set("Content-Type", "application/json")
	json.NewEncoder(w).Encode(map[string]interface{}{
		"momentId":   momentID,
		"totalViews": len(viewers),
		"totalLikes": likesCount,
		"viewers":    viewers,
	})
}
