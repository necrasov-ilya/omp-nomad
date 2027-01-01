package main

import (
	"context"
	"fmt"
	"io"
	"os"
	"os/exec"
	"syscall"
	"time"
	"unsafe"

	"golang.org/x/sys/unix"
)

const supportsPTY = true

// Interactive OMP hosts Collab; print and RPC modes do not. Use a private
// controlling terminal, without passing a shell command or recording its output.
func openPTY(master *os.File) (*os.File, error) {
	fd := int(master.Fd())
	if err := unix.IoctlSetInt(fd, unix.TIOCPTYGRANT, 0); err != nil {
		return nil, fmt.Errorf("grant: %w", err)
	}
	if err := unix.IoctlSetInt(fd, unix.TIOCPTYUNLK, 0); err != nil {
		return nil, fmt.Errorf("unlock: %w", err)
	}
	// TIOCPTYGNAME copies the 128-byte slave device name to the caller.
	var name [128]byte
	_, _, errno := syscall.Syscall(syscall.SYS_IOCTL, uintptr(fd), unix.TIOCPTYGNAME, uintptr(unsafe.Pointer(&name[0])))
	if errno != 0 {
		return nil, fmt.Errorf("name: %w", errno)
	}
	slave, err := os.OpenFile(unix.ByteSliceToString(name[:]), os.O_RDWR|unix.O_NOCTTY, 0)
	if err != nil {
		return nil, err
	}
	if err := unix.IoctlSetWinsize(int(slave.Fd()), unix.TIOCSWINSZ, &unix.Winsize{Row: 50, Col: 128}); err != nil {
		slave.Close()
		return nil, fmt.Errorf("size: %w", err)
	}
	return slave, nil
}

func startPTY(ctx context.Context, cmd *exec.Cmd) (<-chan struct{}, error) {
	master, err := os.OpenFile("/dev/ptmx", os.O_RDWR|unix.O_NOCTTY, 0)
	if err != nil {
		return nil, err
	}
	slave, err := openPTY(master)
	if err != nil {
		master.Close()
		return nil, err
	}
	defer slave.Close()
	cmd.Stdin, cmd.Stdout, cmd.Stderr = slave, slave, slave
	cmd.SysProcAttr = &syscall.SysProcAttr{Setsid: true, Setctty: true, Ctty: 0}
	if err := cmd.Start(); err != nil {
		master.Close()
		return nil, err
	}
	done := make(chan struct{})
	go io.Copy(io.Discard, master)
	go func() {
		cmd.Wait()
		master.Close()
		close(done)
	}()
	go func() {
		select {
		case <-done:
			return
		case <-ctx.Done():
			cmd.Process.Signal(syscall.SIGTERM)
			select {
			case <-done:
			case <-time.After(2 * time.Second):
				cmd.Process.Kill()
			}
		}
	}()
	return done, nil
}
