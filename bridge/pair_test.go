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

// A matrix-only decoder skips the finder patterns. Test the actual 7x7
// targets and separators independently of the payload and snapshot hashes.
func TestFinderPatterns(t *testing.T) {
	for _, size := range []int{180, 458} {
		grid := symbol(strings.Repeat("x", size))
		n := len(grid)
		want := []string{"1111111", "1000001", "1011101", "1011101", "1011101", "1000001", "1111111"}
		for _, origin := range [][2]int{{0, 0}, {n - 7, 0}, {0, n - 7}} {
			for y := -1; y <= 7; y++ {
				for x := -1; x <= 7; x++ {
					ix, iy := origin[0]+x, origin[1]+y
					if ix < 0 || iy < 0 || ix >= n || iy >= n {
						continue
					}
					dark := x >= 0 && x < 7 && y >= 0 && y < 7 && want[y][x] == '1'
					if grid[iy][ix] != dark {
						t.Fatalf("invalid finder at (%d,%d) for %d", ix, iy, size)
					}
				}
			}
		}
	}
}

// Compared cell-for-cell to ZXing level L, mask 0, including both size boundaries.
func TestQR(t *testing.T) {
	for size, want := range map[int]string{
		180: "5c25046ab4326ed1e6cbc3237637969843c3de3934b1b2cb4b8f3d72cb2fe6ea",
		271: "aca0dc2d44e0a7965c256f396dd3abd31f40e6b91f3999b17f71a594ee31f876",
		272: "bef6568b113d47bba82ce1f8c202cb3c1cb60557428300a342416c4493d05aaf",
		458: "06b914d90d67a44d124c4f28a31656cec8c0b55a14fe216374742a10f6ad8972",
	} {
		code := "bivak://pair/v1#" + strings.Repeat("x", size-16)
		if fmt.Sprintf("%x", sha256.Sum256([]byte(renderQR(code)))) != want {
			t.Errorf("changed symbol for %d bytes", size)
		}
	}
}
