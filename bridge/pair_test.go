package main

import (
	"crypto/sha256"
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"runtime"
	"strings"
	"testing"
)

func TestPrivatePair(t *testing.T) {
	file := filepath.Join(t.TempDir(), "private", "pair")
	for _, bad := range []string{"http://test.invalid", "https://u:test@test.invalid", "https://test.invalid/dir", "https://test.invalid?x", "https://test.invalid#x", "https://test.invalid:0", "https://test.invalid:", "https://test.invalid:65536", "https://bad_name.invalid"} {
		if _, err := pair(file, bad, "Test"); err == nil {
			t.Fatal("invalid origin")
		}
	}
	p, err := pair(file, "https://test.invalid/", "Компьютер")
	if err != nil {
		t.Fatal(err)
	}
	if !p.matches(file) || p.URL != "https://test.invalid" {
		t.Fatal("pair not stored")
	}
	raw, err := encoding.DecodeString(strings.TrimPrefix(p.code(), "bivak://pair/v1#"))
	var got pairing
	if err != nil || json.Unmarshal(raw, &got) != nil || got != p {
		t.Fatal("invalid pairing code")
	}
	if _, err := pair(file, p.URL, p.Name); err == nil || !p.matches(file) {
		t.Fatal("pair overwritten")
	}
	if runtime.GOOS != "windows" {
		if err := os.Chmod(file, 0644); err != nil {
			t.Fatal(err)
		}
		if p.matches(file) {
			t.Fatal("insecure file accepted")
		}
	}
	if err := os.Remove(file); err != nil {
		t.Fatal(err)
	}
	if p.matches(file) {
		t.Fatal("reset failed")
	}
}

// Both layouts and byte boundaries were decoded with ZXing 3.5.0.
func TestQR(t *testing.T) {
	for size, want := range map[int]string{
		180: "b7cd2e38f9a4938fc9618019045c72365e21307e62099a428caa6b4be03f1550",
		271: "d7724db9b8c2940c398ffd74bae07beefdc30c0f3a2ba00e19edfbd7930bf66c",
		272: "2d5845f0f09430fad16c4cf8c3842a2a6ff7c9f9b6577a56a04662f79e709152",
		458: "7a8e81587ce7111e262e8f789cfc70d4afde723c663cbad3dbca292d01c28489",
	} {
		code := "bivak://pair/v1#" + strings.Repeat("x", size-16)
		if fmt.Sprintf("%x", sha256.Sum256([]byte(renderQR(code)))) != want {
			t.Errorf("changed symbol for %d bytes", size)
		}
	}
}
