package main

import (
	"bufio"
	"bytes"
	"database/sql"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/cookiejar"
	"os"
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

func ensureLibraSchema(db *sql.DB) {
	if db == nil {
		return
	}
	db.Exec(`CREATE TABLE IF NOT EXISTS libra_memories (
		id TEXT PRIMARY KEY,
		user_id TEXT NOT NULL,
		category TEXT DEFAULT 'note',
		fact TEXT NOT NULL,
		created_at INTEGER NOT NULL
	);`)
	db.Exec(`CREATE INDEX IF NOT EXISTS idx_libra_mem_user ON libra_memories (user_id);`)
}

func registerLibraRoutes(db *sql.DB) {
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

		// Load up to 8 saved Virgo Libra memories for this user
		uid := normalizeUserID(req.UserID)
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
