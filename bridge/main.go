// Bivak Bridge publishes the local OMP Collab registry to a paired phone.
package main

import (
	"context"
	"errors"
	"flag"
	"fmt"
	"io"
	"os"
	"os/exec"
	"os/signal"
	"path/filepath"
	"syscall"

	"golang.org/x/term"
)

const usage = `Usage:
  bivak-bridge pair --relay https://host [--name MacBook]
  bivak-bridge run [--control]
  bivak-bridge reset`

func main() {
	if err := start(os.Args[1:]); err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
}

func start(args []string) error {
	if len(args) == 0 || args[0] == "--help" || args[0] == "help" {
		fmt.Println(usage)
		return nil
	}
	dir, err := os.UserConfigDir()
	if err != nil {
		return err
	}
	file := filepath.Join(dir, "BivakBridge", "pair")
	flags := flag.NewFlagSet("bridge", flag.ContinueOnError)
	flags.SetOutput(io.Discard)
	switch args[0] {
	case "pair":
		relay := flags.String("relay", "", "")
		name := flags.String("name", "Computer", "")
		if flags.Parse(args[1:]) != nil || flags.NArg() != 0 {
			return errors.New(usage)
		}
		if !term.IsTerminal(int(os.Stdout.Fd())) {
			return errors.New("Pairing requires a private interactive terminal.")
		}
		pairing, err := pair(file, *relay, *name)
		if err != nil {
			return err
		}
		fmt.Println("Open Collab in Bivak and scan this private code. Do not share it.")
		fmt.Print(renderQR(pairing.code()))
		fmt.Printf("Or paste this secret in Bivak:\n%s\n\nStart the bridge with: bivak-bridge run\n", pairing.code())
		return nil
	case "reset":
		if len(args) != 1 {
			return errors.New(usage)
		}
		if err := os.Remove(file); err != nil && !errors.Is(err, os.ErrNotExist) {
			return err
		}
		fmt.Println("Pairing removed. Stop existing OMP rooms with /collab stop.")
		return nil
	case "run":
		control := flags.Bool("control", false, "")
		if flags.Parse(args[1:]) != nil || flags.NArg() != 0 {
			return errors.New(usage)
		}
		pairing, err := readPair(file)
		if err != nil {
			return err
		}
		if _, err := exec.LookPath("omp"); err != nil {
			return errors.New("OMP was not found. Make sure omp collab list --json works in this terminal.")
		}
		ctx, cancel := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
		defer cancel()
		if *control {
			fmt.Fprintln(os.Stderr, "Control enabled for writable OMP rooms.")
		} else {
			fmt.Fprintln(os.Stderr, "View only.")
		}
		go watchPair(ctx, cancel, file, pairing)
		return serve(ctx, pairing, registry{name: pairing.Name, control: *control, invoke: runOMP}, func() bool { return pairing.matches(file) })
	default:
		return errors.New(usage)
	}
}
