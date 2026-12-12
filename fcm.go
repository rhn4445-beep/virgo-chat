package main

import (
	"bytes"
	"crypto/rsa"
	"crypto/x509"
	"database/sql"
	"encoding/base64"
	"encoding/json"
	"encoding/pem"
	"fmt"
	"io"
	"log"
	"net/http"
	"net/url"
	"os"
	"strings"
	"sync"
	"time"

	"github.com/golang-jwt/jwt/v5"
)

type firebaseServiceAccount struct {
	ProjectID   string `json:"project_id"`
	PrivateKey  string `json:"private_key"`
	ClientEmail string `json:"client_email"`
	TokenURI    string `json:"token_uri"`
}

var (
	fcmMu          sync.Mutex
	fcmCreds       *firebaseServiceAccount
	fcmCredsLoaded bool
	fcmPrivateKey  *rsa.PrivateKey
	fcmAccessToken string
	fcmTokenExpiry time.Time
	fcmHTTPClient  = &http.Client{Timeout: 12 * time.Second}
	lastPushInfo   = "none"
)

func loadFirebaseServiceAccount() (*firebaseServiceAccount, *rsa.PrivateKey, error) {
	fcmMu.Lock()
	defer fcmMu.Unlock()

	if fcmCredsLoaded {
		if fcmCreds == nil || fcmPrivateKey == nil {
			return nil, nil, fmt.Errorf("FIREBASE_SERVICE_ACCOUNT_JSON not configured")
		}
		return fcmCreds, fcmPrivateKey, nil
	}
	fcmCredsLoaded = true

	raw := strings.TrimSpace(os.Getenv("FIREBASE_SERVICE_ACCOUNT_JSON"))
	if raw == "" {
		b64 := strings.TrimSpace(os.Getenv("FIREBASE_SERVICE_ACCOUNT_B64"))
		if b64 != "" {
			if decoded, err := base64.StdEncoding.DecodeString(b64); err == nil {
				raw = string(decoded)
			}
		}
	}
	if raw == "" {
		return nil, nil, fmt.Errorf("FIREBASE_SERVICE_ACCOUNT_JSON not configured")
	}

	var sa firebaseServiceAccount
	if err := json.Unmarshal([]byte(raw), &sa); err != nil {
		return nil, nil, fmt.Errorf("invalid service account json: %w", err)
	}
	block, _ := pem.Decode([]byte(sa.PrivateKey))
	if block == nil {
		return nil, nil, fmt.Errorf("failed to decode service account PEM")
	}
	keyAny, err := x509.ParsePKCS8PrivateKey(block.Bytes)
	if err != nil {
		return nil, nil, fmt.Errorf("failed to parse PKCS8 key: %w", err)
	}
	rsaKey, ok := keyAny.(*rsa.PrivateKey)
	if !ok {
		return nil, nil, fmt.Errorf("service account key is not RSA")
	}
	if sa.TokenURI == "" {
		sa.TokenURI = "https://oauth2.googleapis.com/token"
	}
	fcmCreds = &sa
	fcmPrivateKey = rsaKey
	return fcmCreds, fcmPrivateKey, nil
}

func getFCMAccessToken() (string, string, error) {
	sa, rsaKey, err := loadFirebaseServiceAccount()
	if err != nil {
		return "", "", err
	}

	fcmMu.Lock()
	if fcmAccessToken != "" && time.Now().Before(fcmTokenExpiry) {
		tok := fcmAccessToken
		fcmMu.Unlock()
		return tok, sa.ProjectID, nil
	}
	fcmMu.Unlock()

	now := time.Now()
	claims := jwt.MapClaims{
		"iss":   sa.ClientEmail,
		"scope": "https://www.googleapis.com/auth/firebase.messaging",
		"aud":   sa.TokenURI,
		"iat":   now.Unix(),
		"exp":   now.Add(55 * time.Minute).Unix(),
	}
	token := jwt.NewWithClaims(jwt.SigningMethodRS256, claims)
	signedJWT, err := token.SignedString(rsaKey)
	if err != nil {
		return "", "", fmt.Errorf("sign jwt: %w", err)
	}

	form := url.Values{}
	form.Set("grant_type", "urn:ietf:params:oauth:grant-type:jwt-bearer")
	form.Set("assertion", signedJWT)

	resp, err := fcmHTTPClient.PostForm(sa.TokenURI, form)
	if err != nil {
		return "", "", fmt.Errorf("oauth token request: %w", err)
	}
	defer resp.Body.Close()

	body, _ := io.ReadAll(resp.Body)
	if resp.StatusCode != http.StatusOK {
		return "", "", fmt.Errorf("oauth token status %d: %s", resp.StatusCode, string(body))
	}

	var parsed struct {
		AccessToken string `json:"access_token"`
		ExpiresIn   int    `json:"expires_in"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil || parsed.AccessToken == "" {
		return "", "", fmt.Errorf("invalid oauth response")
	}

	fcmMu.Lock()
	fcmAccessToken = parsed.AccessToken
	ttl := time.Duration(parsed.ExpiresIn) * time.Second
	if ttl > 5*time.Minute {
		ttl -= 5 * time.Minute
	}
	fcmTokenExpiry = time.Now().Add(ttl)
	fcmMu.Unlock()

	return parsed.AccessToken, sa.ProjectID, nil
}

func (h *Hub) sendFCMPushForEnvelope(targetUser, fromUser, msgID string, raw []byte) {
	var env Envelope
	if err := json.Unmarshal(raw, &env); err != nil {
		return
	}

	switch env.Type {
	case "chat", "media", "call_request", "call_ended", "call_rejected", "call_accepted":
	default:
		return
	}

	normID := normalizeUserID(targetUser)
	var fcmToken string
	err := h.db.QueryRow(
		`SELECT token FROM fcm_tokens WHERE user_id = ? OR user_id = ? OR user_id = ? OR user_id = ? LIMIT 1;`,
		targetUser, normID, "91"+normID, "+91"+normID,
	).Scan(&fcmToken)
	if err != nil || strings.TrimSpace(fcmToken) == "" {
		fcmMu.Lock()
		lastPushInfo = fmt.Sprintf("NO_TOKEN for target=%s (norm=%s, type=%s) at %s", targetUser, normID, env.Type, time.Now().Format(time.RFC3339))
		fcmMu.Unlock()
		return
	}

	accessToken, projectID, err := getFCMAccessToken()
	if err != nil {
		fcmMu.Lock()
		lastPushInfo = fmt.Sprintf("TOKEN_ERR for target=%s: %v", targetUser, err)
		fcmMu.Unlock()
		return
	}

	text := "💬 New message"
	callID := ""
	var payloadMap map[string]interface{}
	if json.Unmarshal(env.Payload, &payloadMap) == nil {
		if cid, ok := payloadMap["callId"].(string); ok {
			callID = cid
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

	msgObj := map[string]interface{}{
		"token": fcmToken,
		"android": map[string]interface{}{
			"priority": "HIGH",
			"ttl":      "60s",
		},
		"data": map[string]string{
			"id":     msgID,
			"sender": fromUser,
			"type":   env.Type,
			"callId": callID,
			"text":   text,
		},
	}

	if env.Type == "chat" || env.Type == "media" {
		msgObj["notification"] = map[string]string{
			"title": fromUser,
			"body":  text,
		}
		msgObj["android"] = map[string]interface{}{
			"priority": "HIGH",
			"ttl":      "60s",
			"notification": map[string]interface{}{
				"channel_id":            "virgo_chat_messages",
				"sound":                 "default",
				"notification_priority": "PRIORITY_MAX",
				"visibility":            "PUBLIC",
			},
		}
	}

	fcmPayload := map[string]interface{}{
		"message": msgObj,
	}

	jsonBytes, err := json.Marshal(fcmPayload)
	if err != nil {
		return
	}

	endpoint := fmt.Sprintf("https://fcm.googleapis.com/v1/projects/%s/messages:send", projectID)
	req, err := http.NewRequest(http.MethodPost, endpoint, bytes.NewReader(jsonBytes))
	if err != nil {
		return
	}
	req.Header.Set("Authorization", "Bearer "+accessToken)
	req.Header.Set("Content-Type", "application/json")

	resp, err := fcmHTTPClient.Do(req)
	if err != nil {
		log.Printf("FCM send error to %s: %v", targetUser, err)
		return
	}
	defer resp.Body.Close()
	respBody, _ := io.ReadAll(resp.Body)

	if resp.StatusCode == http.StatusOK {
		log.Printf("📲 FCM push delivered to %s (type=%s)", targetUser, env.Type)
		fcmMu.Lock()
		lastPushInfo = fmt.Sprintf("OK 200 to %s (type=%s) at %s", targetUser, env.Type, time.Now().Format(time.RFC3339))
		fcmMu.Unlock()
	} else {
		log.Printf("⚠️ FCM push failed for %s (status=%d): %s", targetUser, resp.StatusCode, string(respBody))
		fcmMu.Lock()
		lastPushInfo = fmt.Sprintf("ERR %d to %s (type=%s): %s", resp.StatusCode, targetUser, env.Type, string(respBody))
		fcmMu.Unlock()
		if resp.StatusCode == http.StatusNotFound || strings.Contains(string(respBody), "UNREGISTERED") {
			_, _ = h.db.Exec(`DELETE FROM fcm_tokens WHERE token = ?;`, fcmToken)
		}
	}
}

func handleFCMRegister(db *sql.DB, w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.Header().Set("Access-Control-Allow-Methods", "POST, OPTIONS")
	w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
	if r.Method == http.MethodOptions {
		w.WriteHeader(http.StatusOK)
		return
	}
	if r.Method != http.MethodPost {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}

	var req struct {
		UserID string `json:"userId"`
		Token  string `json:"token"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		http.Error(w, "invalid json", http.StatusBadRequest)
		return
	}
	uid := normalizeUserID(req.UserID)
	tok := strings.TrimSpace(req.Token)
	if uid == "" || tok == "" {
		http.Error(w, "userId and token required", http.StatusBadRequest)
		return
	}

	_, err := db.Exec(
		`INSERT OR REPLACE INTO fcm_tokens (user_id, token, updated_at) VALUES (?, ?, ?);`,
		uid, tok, time.Now().UnixMilli(),
	)
	if err != nil {
		http.Error(w, err.Error(), http.StatusInternalServerError)
		return
	}
	log.Printf("📲 Registered FCM token for %s", uid)
	w.WriteHeader(http.StatusOK)
}

func handleFCMUnregister(db *sql.DB, w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.Header().Set("Access-Control-Allow-Methods", "POST, OPTIONS")
	w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
	if r.Method == http.MethodOptions {
		w.WriteHeader(http.StatusOK)
		return
	}
	if r.Method != http.MethodPost {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}

	var req struct {
		UserID string `json:"userId"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err == nil {
		uid := normalizeUserID(req.UserID)
		if uid != "" {
			_, _ = db.Exec(`DELETE FROM fcm_tokens WHERE user_id = ?;`, uid)
			log.Printf("🔕 Unregistered FCM token for %s", uid)
		}
	}
	w.WriteHeader(http.StatusOK)
}

func handleFCMStatus(db *sql.DB, w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.Header().Set("Content-Type", "application/json")
	_, projectID, err := getFCMAccessToken()
	var count int
	_ = db.QueryRow(`SELECT COUNT(*) FROM fcm_tokens;`).Scan(&count)
	var users []string
	if rows, qErr := db.Query(`SELECT user_id FROM fcm_tokens ORDER BY updated_at DESC LIMIT 20;`); qErr == nil {
		for rows.Next() {
			var u string
			if rows.Scan(&u) == nil {
				users = append(users, u)
			}
		}
		rows.Close()
	}
	errStr := ""
	if err != nil {
		errStr = err.Error()
	}
	fcmMu.Lock()
	lp := lastPushInfo
	fcmMu.Unlock()
	json.NewEncoder(w).Encode(map[string]interface{}{
		"configured":      err == nil,
		"projectId":       projectID,
		"registeredCount": count,
		"registeredUsers": users,
		"lastPush":        lp,
		"error":           errStr,
	})
}
