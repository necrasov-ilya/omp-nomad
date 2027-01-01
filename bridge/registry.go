package main

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"net/url"
	"os/exec"
	"path"
	"regexp"
	"strings"
	"time"
)

type registry struct {
	name    string
	control bool
	invoke  func(context.Context, ...string) ([]byte, error)
}

type request struct {
	Op         string `json:"op"`
	ID         string `json:"id"`
	Generation int64  `json:"generation"`
	SessionID  string `json:"sessionId"`
	Access     string `json:"access"`
}

type session struct {
	ID         string `json:"id"`
	Generation int64  `json:"generation"`
	SessionID  string `json:"sessionId"`
	Title      string `json:"title"`
	Project    string `json:"project"`
	Model      string `json:"model"`
	Busy       *bool  `json:"busy"`
	Access     string `json:"access"`
}

type listing struct {
	Name     string    `json:"name"`
	Sessions []session `json:"sessions"`
}

type replyError struct {
	Error string `json:"error"`
}
type replyLink struct {
	URL string `json:"url"`
}

type limitedOutput struct{ buf bytes.Buffer }

func (o *limitedOutput) Write(p []byte) (int, error) {
	if len(p)+o.buf.Len() > 2<<20 {
		return 0, errors.New("excessive OMP output")
	}
	return o.buf.Write(p)
}

func runOMP(ctx context.Context, args ...string) ([]byte, error) {
	cmd := exec.CommandContext(ctx, "omp", args...)
	cmd.WaitDelay = time.Second
	var output limitedOutput
	cmd.Stdout = &output
	// Never forward the CLI's diagnostic stream or a capability to the terminal.
	err := cmd.Run()
	return output.buf.Bytes(), err
}

func label(s string) string {
	s = strings.Map(func(r rune) rune {
		if invalidLabel(r) {
			return ' '
		}
		return r
	}, s)
	runes := []rune(strings.TrimSpace(s))
	return string(runes[:min(len(runes), 128)])
}

// Matches OMP 19.8.9 registry v1, except flag-like selectors.
var instanceID = regexp.MustCompile(`^[a-z0-9][a-z0-9-]{7,63}$`)

func (r registry) sessions(ctx context.Context) ([]session, error) {
	b, err := r.invoke(ctx, "collab", "list", "--json")
	if err != nil {
		return nil, err
	}
	var raw struct {
		Version int
		Hosts   []struct {
			InstanceID, SessionID, SessionName, CWD, Access string
			Generation                                      int64
			RelayConnected                                  bool
			Model                                           struct{ Provider, ID string }
			Busy                                            *bool
		}
	}
	if json.Unmarshal(b, &raw) != nil || raw.Version != 1 || raw.Hosts == nil {
		return nil, errors.New("unknown OMP registry")
	}
	available := make([]session, 0, len(raw.Hosts))
	for _, h := range raw.Hosts {
		if !h.RelayConnected || h.Generation < 1 || !instanceID.MatchString(h.InstanceID) || strings.TrimSpace(h.SessionID) == "" || h.Access != "control" && h.Access != "view" {
			continue
		}
		if !r.control {
			h.Access = "view"
		}
		project := path.Base(strings.ReplaceAll(h.CWD, `\`, "/"))
		if project == "." || project == "/" {
			project = ""
		}
		model := strings.Trim(h.Model.Provider+"/"+h.Model.ID, "/")
		available = append(available, session{h.InstanceID, h.Generation, h.SessionID, label(h.SessionName), label(project), label(model), h.Busy, h.Access})
	}
	return available, nil
}

func validLink(raw, access string) bool {
	u, err := url.Parse(raw)
	if err != nil || len(raw) > 4096 || u.Scheme != "https" || u.Hostname() == "" || u.User != nil || u.Fragment == "" {
		return false
	}
	// A v3 control capability includes a 16-byte write token. Never expose it
	// on the view path, even if an incompatible CLI labels it as read-only.
	secret, err := encoding.DecodeString(u.Fragment[strings.LastIndexAny(u.Fragment, ".#")+1:])
	return err == nil && (access == "view" && len(secret) == 32 || access == "control" && len(secret) == 48)
}

func (r registry) respond(ctx context.Context, data []byte) any {
	var q request
	if json.Unmarshal(data, &q) != nil || q.Op != "list" && q.Op != "link" {
		return replyError{"denied"}
	}
	if q.Op == "link" && q.Access != "view" && !(q.Access == "control" && r.control) {
		return replyError{"denied"}
	}
	// Re-query before each link, including after a reconnect or a /resume.
	live, err := r.sessions(ctx)
	if err != nil {
		return replyError{"offline"}
	}
	if q.Op == "list" {
		return listing{r.name, live}
	}
	for _, s := range live {
		if q.ID != s.ID || q.Generation != s.Generation || q.SessionID != s.SessionID {
			continue
		}
		if q.Access == "control" && s.Access != "control" {
			return replyError{"denied"}
		}
		args := []string{"collab", "link", s.ID}
		if q.Access == "view" {
			args = append(args, "--view")
		}
		b, err := r.invoke(ctx, append(args, "--json")...)
		if err != nil {
			return replyError{"stale"}
		}
		var link struct {
			Version                 int
			InstanceID, Access, URL string
			Generation              int64
		}
		if json.Unmarshal(b, &link) != nil || link.Version != 1 || link.InstanceID != s.ID || link.Generation != s.Generation {
			return replyError{"stale"}
		}
		if link.Access != q.Access || !validLink(link.URL, q.Access) {
			return replyError{"denied"}
		}
		return replyLink{link.URL}
	}
	return replyError{"stale"}
}
