//go:build !darwin

package main

import (
	"context"
	"errors"
	"os/exec"
)

const supportsPTY = false

func startPTY(context.Context, *exec.Cmd) (<-chan struct{}, error) {
	return nil, errors.New("background OMP sessions require macOS")
}
