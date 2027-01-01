package main

import (
	"context"
	"crypto/rand"
	"encoding/base64"
	"encoding/json"
	"errors"
	"net/netip"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"runtime"
	"strconv"
	"strings"
	"time"
	"unicode"
)

var encoding = base64.RawURLEncoding.Strict()

type pairing struct {
	Version int    `json:"v"`
	URL     string `json:"url"`
	Key     string `json:"key"`
	Name    string `json:"name"`
}

func (p pairing) bytes() []byte { b, _ := json.Marshal(p); return b }
func (p pairing) code() string  { return "bivak://pair/v1#" + encoding.EncodeToString(p.bytes()) }

var dnsLabel = regexp.MustCompile(`^[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?$`)

func validOrigin(origin string) bool {
	u, err := url.Parse(origin)
	if err != nil || u.Scheme != "https" || "https://"+u.Host != origin || strings.HasSuffix(u.Host, ":") || strings.Contains(u.Host, "%") {
		return false
	}
	if port := u.Port(); port != "" {
		n, err := strconv.Atoi(port)
		if err != nil || n < 1 || n > 65535 {
			return false
		}
	}
	host := u.Hostname()
	if addr, err := netip.ParseAddr(host); err == nil {
		return addr.Is6() == strings.HasPrefix(u.Host, "[")
	}
	if strings.HasPrefix(u.Host, "[") {
		return false
	}
	for _, part := range strings.Split(strings.TrimSuffix(host, "."), ".") {
		if !dnsLabel.MatchString(part) {
			return false
		}
	}
	return true
}

func invalidLabel(r rune) bool {
	return unicode.IsControl(r) || r >= 0x202a && r <= 0x202e || r >= 0x2066 && r <= 0x2069
}

func (p pairing) valid() bool {
	key, err := encoding.DecodeString(p.Key)
	return err == nil && len(key) == 32 && encoding.EncodeToString(key) == p.Key &&
		p.Version == 1 && validOrigin(p.URL) && len(p.code()) <= maxQRBytes &&
		strings.TrimSpace(p.Name) != "" && len([]rune(p.Name)) <= 48 && strings.IndexFunc(p.Name, invalidLabel) < 0
}

func privateFile(f os.FileInfo) bool {
	return runtime.GOOS == "windows" || f.Mode().Perm()&0077 == 0
}

func pair(file, relay, name string) (pairing, error) {
	var key [32]byte
	rand.Read(key[:])
	p := pairing{1, strings.TrimSuffix(strings.TrimSpace(relay), "/"), encoding.EncodeToString(key[:]), strings.TrimSpace(name)}
	if !p.valid() {
		return pairing{}, errors.New("Use an HTTPS origin without a path and a short computer name.")
	}
	dir := filepath.Dir(file)
	if err := os.MkdirAll(dir, 0700); err != nil {
		return pairing{}, err
	}
	if info, err := os.Lstat(dir); err != nil || !info.IsDir() || !privateFile(info) {
		return pairing{}, errors.New("Use a private configuration directory.")
	}
	data, err := protect(p.bytes())
	if err != nil {
		return pairing{}, err
	}
	out, err := os.OpenFile(file, os.O_CREATE|os.O_EXCL|os.O_WRONLY, 0600)
	if errors.Is(err, os.ErrExist) {
		return pairing{}, errors.New("Already paired. Use reset before pairing again.")
	}
	if err != nil {
		return pairing{}, err
	}
	_, writeErr := out.Write(data)
	if err := errors.Join(writeErr, out.Close()); err != nil {
		os.Remove(file)
		return pairing{}, err
	}
	return p, nil
}

func readPair(file string) (pairing, error) {
	invalid := errors.New("No valid private pairing. Run bivak-bridge pair --relay https://host first.")
	dir, err := os.Lstat(filepath.Dir(file))
	if err != nil || !dir.IsDir() || !privateFile(dir) {
		return pairing{}, invalid
	}
	f, err := os.Lstat(file)
	if err != nil || !f.Mode().IsRegular() || !privateFile(f) || f.Size() < 1 || f.Size() > 16384 {
		return pairing{}, invalid
	}
	data, err := os.ReadFile(file)
	if err != nil {
		return pairing{}, invalid
	}
	data, err = unprotect(data)
	var p pairing
	if err != nil || json.Unmarshal(data, &p) != nil || !p.valid() {
		return pairing{}, invalid
	}
	return p, nil
}

func (p pairing) matches(file string) bool {
	other, err := readPair(file)
	return err == nil && p == other
}

func watchPair(ctx context.Context, cancel context.CancelFunc, file string, p pairing) {
	ticker := time.NewTicker(2 * time.Second)
	defer ticker.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
			if !p.matches(file) {
				cancel()
				return
			}
		}
	}
}
