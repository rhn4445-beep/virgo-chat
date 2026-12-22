package main

import (
	"bufio"
	"bytes"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/cookiejar"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"
)

const libraDefaultURL = "https://libra-ai-ayeh.onrender.com"

var (
	libraMu     sync.Mutex
	libraClient *http.Client
)

func getLibraBaseURL() string {
	u := strings.TrimSpace(strings.TrimRight(os.Getenv("LIBRA_API_URL"), "/"))
	if u == "" {
		return libraDefaultURL
	}
	return u
}

func getLibraClient() *http.Client {
	libraMu.Lock()
	defer libraMu.Unlock()
	if libraClient == nil {
		jar, _ := cookiejar.New(nil)
		libraClient = &http.Client{
			Jar:     jar,
			Timeout: 60 * time.Second,
		}
	}
	return libraClient
}

func authenticateLibra(pin string) bool {
	pin = strings.TrimSpace(pin)
	if pin == "" {
		pin = strings.TrimSpace(os.Getenv("LIBRA_PIN"))
	}
	if pin == "" {
		return false
	}
	body, _ := json.Marshal(map[string]string{"pin": pin})
	req, _ := http.NewRequest(http.MethodPost, getLibraBaseURL()+"/api/auth/verify", bytes.NewReader(body))
	req.Header.Set("Content-Type", "application/json")
	resp, err := getLibraClient().Do(req)
	if err != nil {
		return false
	}
	defer resp.Body.Close()
	return resp.StatusCode == http.StatusOK
}

func ensureLibraSchema(db *VirgoDB) {
	if db == nil {
		return
	}
	intType := "INTEGER"
	if db.IsPostgres {
		intType = "BIGINT"
	}
	db.Exec(fmt.Sprintf(`CREATE TABLE IF NOT EXISTS libra_memories (
		id TEXT PRIMARY KEY,
		user_id TEXT NOT NULL,
		category TEXT DEFAULT 'note',
		fact TEXT NOT NULL,
		created_at %s NOT NULL
	);`, intType))
	db.Exec(`CREATE INDEX IF NOT EXISTS idx_libra_mem_user ON libra_memories (user_id);`)
	if db.IsPostgres {
		db.Exec(`ALTER TABLE libra_memories ENABLE ROW LEVEL SECURITY;`)
	}
}

func registerLibraRoutes(db *VirgoDB) {
	ensureLibraSchema(db)

	http.HandleFunc("/api/libra/auth", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "POST, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
		w.Header().Set("Content-Type", "application/json")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusOK)
			return
		}
		var req struct {
			Pin string `json:"pin"`
		}
		_ = json.NewDecoder(r.Body).Decode(&req)
		ok := authenticateLibra(req.Pin)
		json.NewEncoder(w).Encode(map[string]any{"ok": ok})
	})

	http.HandleFunc("/api/libra/ask", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "POST, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
		w.Header().Set("Content-Type", "application/json")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusOK)
			return
		}
		if r.Method != http.MethodPost {
			http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
			return
		}

		var req struct {
			UserID  string `json:"userId"`
			Prompt  string `json:"prompt"`
			Context string `json:"context"`
			Action  string `json:"action"`
			Pin     string `json:"pin"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": "Invalid JSON"})
			return
		}

		if strings.TrimSpace(req.Pin) != "" {
			authenticateLibra(req.Pin)
		}

		// Load logged-in user profile from profiles table
		uid := normalizeUserID(req.UserID)
		var profName, profAbout string
		if db != nil && uid != "" {
			_ = db.QueryRow(
				`SELECT COALESCE(display_name, ''), COALESCE(about, '') FROM profiles WHERE user_id = ? OR user_id = ? OR user_id = ? LIMIT 1;`,
				uid, strings.TrimSpace(req.UserID), "+91"+uid,
			).Scan(&profName, &profAbout)
		}

		// Load up to 8 saved Virgo Libra memories for this user
		var memFacts []string
		if db != nil && uid != "" {
			rows, err := db.Query(`SELECT fact FROM libra_memories WHERE user_id = ? ORDER BY created_at DESC LIMIT 8;`, uid)
			if err == nil {
				for rows.Next() {
					var f string
					if rows.Scan(&f) == nil && f != "" {
						memFacts = append(memFacts, "- "+f)
					}
				}
				rows.Close()
			}
		}

		var sb strings.Builder
		switch strings.ToLower(strings.TrimSpace(req.Action)) {
		case "translate":
			sb.WriteString("Translate the following message clearly into natural English (or if already English, translate to Hindi/Gujarati as requested):\n")
		case "explain":
			sb.WriteString("Explain this message clearly and concisely:\n")
		case "summarize":
			sb.WriteString("Summarize these chat messages into short, clear bullet points:\n")
		case "draft_reply":
			sb.WriteString("Draft a natural, polite, ready-to-send reply to this message (reply text only, no extra commentary):\n")
		}
		if uid != "" || profName != "" || profAbout != "" {
			sb.WriteString("Logged-in User Profile:\n")
			if uid != "" {
				sb.WriteString("- User ID: " + uid + "\n")
			}
			if strings.TrimSpace(profName) != "" {
				sb.WriteString("- Name: " + strings.TrimSpace(profName) + "\n")
			}
			if strings.TrimSpace(profAbout) != "" {
				sb.WriteString("- Bio / Details: " + strings.TrimSpace(profAbout) + "\n")
			}
			sb.WriteString("\n")
		}
		if strings.TrimSpace(req.Context) != "" {
			sb.WriteString("Chat Context:\n")
			sb.WriteString(strings.TrimSpace(req.Context))
			sb.WriteString("\n\n")
		}
		if len(memFacts) > 0 {
			sb.WriteString("Saved User Memories:\n")
			sb.WriteString(strings.Join(memFacts, "\n"))
			sb.WriteString("\n\n")
		}
		if strings.TrimSpace(req.Prompt) != "" {
			sb.WriteString(strings.TrimSpace(req.Prompt))
		}
		fullMessage := strings.TrimSpace(sb.String())
		if fullMessage == "" {
			json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": "Prompt is required"})
			return
		}

		reply, pinReq, err := callLibraChat(fullMessage, req.Pin)
		if err != nil {
			json.NewEncoder(w).Encode(map[string]any{
				"ok":          false,
				"pinRequired": pinReq,
				"error":       err.Error(),
			})
			return
		}
		json.NewEncoder(w).Encode(map[string]any{
			"ok":    true,
			"reply": reply,
		})
	})

	http.HandleFunc("/api/libra/memories", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
		w.Header().Set("Content-Type", "application/json")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusOK)
			return
		}

		uid := normalizeUserID(r.URL.Query().Get("userId"))
		switch r.Method {
		case http.MethodGet:
			var list []map[string]any
			if db != nil {
				rows, err := db.Query(`SELECT id, category, fact, created_at FROM libra_memories WHERE user_id = ? ORDER BY created_at DESC LIMIT 100;`, uid)
				if err == nil {
					for rows.Next() {
						var id, cat, fact string
						var ts int64
						if rows.Scan(&id, &cat, &fact, &ts) == nil {
							list = append(list, map[string]any{"id": id, "category": cat, "fact": fact, "createdAt": ts})
						}
					}
					rows.Close()
				}
			}
			if list == nil {
				list = []map[string]any{}
			}
			json.NewEncoder(w).Encode(map[string]any{"ok": true, "memories": list})

		case http.MethodPost:
			var req struct {
				UserID   string `json:"userId"`
				Category string `json:"category"`
				Fact     string `json:"fact"`
			}
			if err := json.NewDecoder(r.Body).Decode(&req); err != nil || strings.TrimSpace(req.Fact) == "" {
				json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": "fact required"})
				return
			}
			targetUID := normalizeUserID(req.UserID)
			if targetUID == "" {
				targetUID = uid
			}
			cat := strings.TrimSpace(req.Category)
			if cat == "" {
				cat = "note"
			}
			id := fmt.Sprintf("mem-%d", time.Now().UnixNano())
			now := time.Now().UnixMilli()
			if db != nil {
				db.Exec(`INSERT INTO libra_memories (id, user_id, category, fact, created_at) VALUES (?, ?, ?, ?, ?);`,
					id, targetUID, cat, strings.TrimSpace(req.Fact), now)
			}
			// Best-effort sync to Libra server if authenticated
			go func(c, f string) {
				b, _ := json.Marshal(map[string]string{"category": c, "fact": f})
				rq, _ := http.NewRequest(http.MethodPost, getLibraBaseURL()+"/api/memories", bytes.NewReader(b))
				rq.Header.Set("Content-Type", "application/json")
				if rs, err := getLibraClient().Do(rq); err == nil {
					rs.Body.Close()
				}
			}(cat, strings.TrimSpace(req.Fact))

			json.NewEncoder(w).Encode(map[string]any{"ok": true, "id": id})

		case http.MethodDelete:
			id := strings.TrimSpace(r.URL.Query().Get("id"))
			if db != nil && id != "" {
				db.Exec(`DELETE FROM libra_memories WHERE id = ?;`, id)
			}
			json.NewEncoder(w).Encode(map[string]any{"ok": true})
		}
	})
}

func callLibraChat(message, pin string) (string, bool, error) {
	doReq := func() (*http.Response, error) {
		payload, _ := json.Marshal(map[string]any{
			"message":    message,
			"agent_mode": false,
		})
		req, err := http.NewRequest(http.MethodPost, getLibraBaseURL()+"/api/chat", bytes.NewReader(payload))
		if err != nil {
			return nil, err
		}
		req.Header.Set("Content-Type", "application/json")
		return getLibraClient().Do(req)
	}

	resp, err := doReq()
	if err != nil {
		return "", false, err
	}
	if resp.StatusCode == http.StatusUnauthorized || resp.StatusCode == http.StatusForbidden {
		resp.Body.Close()
		if authenticateLibra(pin) {
			resp, err = doReq()
			if err != nil {
				return "", false, err
			}
		} else {
			return "", true, fmt.Errorf("Libra PIN required")
		}
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		raw, _ := io.ReadAll(io.LimitReader(resp.Body, 512))
		return "", resp.StatusCode == 401, fmt.Errorf("Libra HTTP %d: %s", resp.StatusCode, strings.TrimSpace(string(raw)))
	}

	var out strings.Builder
	scanner := bufio.NewScanner(resp.Body)
	scanner.Buffer(make([]byte, 0, 64*1024), 1024*1024)
	for scanner.Scan() {
		line := scanner.Text()
		if !strings.HasPrefix(line, "data: ") {
			continue
		}
		var ev struct {
			Type    string `json:"type"`
			Text    string `json:"text"`
			Message string `json:"message"`
		}
		if json.Unmarshal([]byte(strings.TrimPrefix(line, "data: ")), &ev) == nil {
			switch ev.Type {
			case "chunk", "media":
				out.WriteString(ev.Text)
			case "error":
				return "", false, fmt.Errorf("%s", ev.Message)
			}
		}
	}
	result := strings.TrimSpace(out.String())
	if result == "" {
		return "Done (no response text).", false, nil
	}
	return result, false, nil
}

func init() {
	// Register voice note transcription route on DefaultServeMux
	http.HandleFunc("/api/libra/transcribe", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "POST, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
		w.Header().Set("Content-Type", "application/json")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusOK)
			return
		}
		if r.Method != http.MethodPost {
			http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
			return
		}
		var req struct {
			URL      string `json:"url"`
			MimeType string `json:"mimeType"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil || strings.TrimSpace(req.URL) == "" {
			json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": "Audio URL required"})
			return
		}

		var audioBytes []byte
		u := strings.TrimSpace(req.URL)
		if idx := strings.Index(u, "/uploads/"); idx >= 0 {
			fileID := strings.TrimPrefix(u[idx:], "/uploads/")
			if fileID != "" && !strings.Contains(fileID, "/") && !strings.Contains(fileID, "..") {
				if diskBytes, err := os.ReadFile(filepath.Join("./uploads", fileID)); err == nil && len(diskBytes) > 0 {
					audioBytes = diskBytes
				} else if supaBytes, ok := fetchBytesFromSupabaseStorage(fileID); ok {
					audioBytes = supaBytes
				}
			}
		}
		if len(audioBytes) == 0 && (strings.HasPrefix(u, "http://") || strings.HasPrefix(u, "https://")) {
			resp, err := (&http.Client{Timeout: 30 * time.Second}).Get(u)
			if err == nil {
				audioBytes, _ = io.ReadAll(io.LimitReader(resp.Body, 15<<20))
				resp.Body.Close()
			}
		}
		if len(audioBytes) == 0 {
			json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": "Could not load audio file"})
			return
		}

		apiKey := strings.TrimSpace(os.Getenv("GEMINI_API_KEY"))
		if apiKey == "" {
			json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": "Set GEMINI_API_KEY on Render to enable voice transcription"})
			return
		}
		mime := strings.TrimSpace(req.MimeType)
		if mime == "" {
			mime = "audio/mp4"
		}
		gemReq, _ := json.Marshal(map[string]any{
			"contents": []map[string]any{
				{
					"parts": []map[string]any{
						{"text": "Transcribe this voice note accurately in its original language. Return only the transcribed text."},
						{"inline_data": map[string]string{
							"mime_type": mime,
							"data":      base64.StdEncoding.EncodeToString(audioBytes),
						}},
					},
				},
			},
		})
		endpoint := "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=" + apiKey
		resp, err := (&http.Client{Timeout: 45 * time.Second}).Post(endpoint, "application/json", bytes.NewReader(gemReq))
		if err != nil {
			json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": err.Error()})
			return
		}
		defer resp.Body.Close()
		var gemResp struct {
			Candidates []struct {
				Content struct {
					Parts []struct {
						Text string `json:"text"`
					} `json:"parts"`
				} `json:"content"`
			} `json:"candidates"`
		}
		if err := json.NewDecoder(resp.Body).Decode(&gemResp); err != nil || len(gemResp.Candidates) == 0 || len(gemResp.Candidates[0].Content.Parts) == 0 {
			json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": "Transcription failed"})
			return
		}
		text := strings.TrimSpace(gemResp.Candidates[0].Content.Parts[0].Text)
		json.NewEncoder(w).Encode(map[string]any{"ok": true, "text": text})
	})
}
