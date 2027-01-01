package main

import "strings"

// The pairing code stays local. Two byte-mode QR layouts are sufficient for
// all supported origins and computer names. Both have four RS blocks.
const maxQRBytes = 458

type layout struct {
	version, codewords, parity int
	centers                    []int
}

func symbol(text string) [][]bool {
	q := layout{10, 346, 18, []int{6, 28, 50}}
	if len(text) > 271 {
		q = layout{14, 581, 30, []int{6, 26, 46, 66}}
	}
	if len(text) > maxQRBytes {
		return nil
	}
	data := q.encode(text)
	n := 17 + 4*q.version
	cells := make([][]bool, n)
	fixed := make([][]bool, n)
	for y := range n {
		cells[y] = make([]bool, n)
		fixed[y] = make([]bool, n)
	}
	mark := func(x, y int, dark bool) {
		if x >= 0 && x < n && y >= 0 && y < n {
			cells[y][x] = dark
			fixed[y][x] = true
		}
	}
	for i := range n {
		mark(i, 6, i%2 == 0)
		mark(6, i, i%2 == 0)
	}
	square := func(cx, cy, r int) {
		for dx := -r; dx <= r; dx++ {
			for dy := -r; dy <= r; dy++ {
				d := max(dx, -dx, dy, -dy)
				// Finder: black outer ring, white inner ring, black 3x3 core.
				// Its fourth ring is the white separator. Alignment uses 5x5.
				mark(cx+dx, cy+dy, (r == 4 && (d == 3 || d <= 1)) || (r == 2 && d != 1))
			}
		}
	}
	square(3, 3, 4)
	square(n-4, 3, 4)
	square(3, n-4, 4)
	for _, x := range q.centers {
		for _, y := range q.centers {
			if x == 6 && (y == 6 || y == n-7) || x == n-7 && y == 6 {
				continue
			}
			square(x, y, 2)
		}
	}

	// Version information and format bits for level L, mask 0.
	rem := q.version
	for range 12 {
		rem <<= 1
		if rem&0x1000 != 0 {
			rem ^= 0x1f25
		}
	}
	version := q.version<<12 | rem
	for i := range 18 {
		x, y := n-11+i%3, i/3
		mark(x, y, version>>i&1 == 1)
		mark(y, x, version>>i&1 == 1)
	}
	format := func(i int) bool { return 0x77c4>>i&1 == 1 }
	for i := range 6 {
		mark(8, i, format(i))
	}
	mark(8, 7, format(6))
	mark(8, 8, format(7))
	mark(7, 8, format(8))
	for i := 9; i < 15; i++ {
		mark(14-i, 8, format(i))
	}
	for i := range 8 {
		mark(n-1-i, 8, format(i))
	}
	for i := 8; i < 15; i++ {
		mark(8, n-15+i, format(i))
	}
	mark(8, n-8, true)

	// The data zigzags in vertical pairs, skipping the timing column.
	bit, up := 0, true
	for right := n - 1; right > 0; right -= 2 {
		if right == 6 {
			right--
		}
		for row := range n {
			y := row
			if up {
				y = n - 1 - row
			}
			for x := right; x >= right-1; x-- {
				if fixed[y][x] {
					continue
				}
				dark := bit < len(data)*8 && data[bit/8]>>(7-bit%8)&1 == 1
				cells[y][x] = dark != ((x+y)%2 == 0)
				bit++
			}
		}
		up = !up
	}
	return cells
}

func (q layout) encode(text string) []byte {
	size := q.codewords - 4*q.parity
	// Byte-mode marker, 16-bit count, payload and a four-bit terminator.
	data := []byte{0x40 | byte(len(text)>>12), byte(len(text) >> 4), byte(len(text) << 4)}
	for i := range len(text) {
		data[i+2] |= text[i] >> 4
		data = append(data, text[i]<<4)
	}
	for pad := byte(0xec); len(data) < size; pad ^= 0xfd {
		data = append(data, pad)
	}
	var blocks, checks [4][]byte
	for i := range blocks {
		length := size / 4
		if i >= 4-size%4 {
			length++
		}
		blocks[i] = data[:length]
		data = data[length:]
		checks[i] = parity(blocks[i], q.parity)
	}
	result := make([]byte, 0, q.codewords)
	for _, group := range [][4][]byte{blocks, checks} {
		for i := range len(group[3]) {
			for _, block := range group {
				if i < len(block) {
					result = append(result, block[i])
				}
			}
		}
	}
	return result
}

// Reed-Solomon error correction over the QR field with primitive polynomial 0x11d.
func parity(data []byte, count int) []byte {
	multiply := func(a, b byte) byte {
		var v byte
		for b != 0 {
			if b&1 != 0 {
				v ^= a
			}
			if a >= 0x80 {
				a = a<<1 ^ 0x1d
			} else {
				a <<= 1
			}
			b >>= 1
		}
		return v
	}
	generator := []byte{1}
	root := byte(1)
	for range count {
		generator = append(generator, 0)
		for i := len(generator) - 1; i >= 1; i-- {
			generator[i] ^= multiply(root, generator[i-1])
		}
		root = multiply(root, 2)
	}
	rem := make([]byte, count)
	for _, v := range data {
		leading := rem[0] ^ v
		copy(rem, rem[1:])
		rem[count-1] = 0
		for i := range rem {
			rem[i] ^= multiply(generator[i+1], leading)
		}
	}
	return rem
}

func renderQR(code string) string {
	cells := symbol(code)
	n := len(cells)
	dark := func(x, y int) bool { return x >= 0 && y >= 0 && x < n && y < n && cells[y][x] }
	var out strings.Builder
	for y := -4; y < n+4; y += 2 {
		out.WriteString("\x1b[30;107m")
		for x := -4; x < n+4; x++ {
			top, bottom := dark(x, y), dark(x, y+1)
			switch {
			case top && bottom:
				out.WriteRune('█')
			case top:
				out.WriteRune('▀')
			case bottom:
				out.WriteRune('▄')
			default:
				out.WriteByte(' ')
			}
		}
		out.WriteString("\x1b[0m\n")
	}
	return out.String()
}
