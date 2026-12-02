package main

import (
	"encoding/binary"
	"math"
	"testing"
)

func fixedPacket(action byte, x, y float32) []byte {
	packet := make([]byte, inputSize)
	packet[0] = action
	binary.BigEndian.PutUint32(packet[1:5], math.Float32bits(x))
	binary.BigEndian.PutUint32(packet[5:9], math.Float32bits(y))
	return packet
}

func textPacket(deleteBefore uint16, text string, enter bool) []byte {
	packet := make([]byte, inputSize+len(text))
	packet[0] = 6
	if enter {
		packet[1] = 1
	}
	binary.BigEndian.PutUint16(packet[2:4], deleteBefore)
	binary.BigEndian.PutUint16(packet[4:6], uint16(len(text)))
	copy(packet[inputSize:], text)
	return packet
}

func keyPacket(code int32) []byte {
	packet := make([]byte, inputSize)
	packet[0] = 7
	binary.BigEndian.PutUint32(packet[1:5], uint32(code))
	return packet
}

// The viewer input stream now also carries composed text and
// special keys for seamless keyboard typing; the relay must accept
// exactly the streams the phone can parse and nothing beyond.
func TestValidInputStreams(t *testing.T) {
	valid := map[string][]byte{
		"touch":        fixedPacket(0, 0.5, 0.5),
		"back":         fixedPacket(4, 0, 0),
		"quality hint": fixedPacket(5, 0.55, 0),
		"text":         textPacket(0, "Xin chào kiến", false),
		"text + enter": textPacket(2, "ok", true),
		"delete only":  textPacket(3, "", false),
		"key enter":    keyPacket(66),
		"mixed": append(append(textPacket(0, "a", false),
			fixedPacket(2, 0.1, 0.2)...), keyPacket(67)...),
	}
	for name, packet := range valid {
		if !validInput(packet) {
			t.Errorf("%s: valid stream rejected", name)
		}
	}
	invalid := map[string][]byte{
		"empty":        {},
		"short fixed":  fixedPacket(0, 0.5, 0.5)[:8],
		"bad action":   fixedPacket(8, 0.5, 0.5),
		"bad coords":   fixedPacket(0, 1.5, 0.5),
		"text cut":     textPacket(0, "hello", false)[:12],
		"text too big": textPacket(0, string(make([]byte, 513)), false),
		"delete huge":  textPacket(4097, "", false),
		"key too big":  keyPacket(301),
		"key negative": keyPacket(-1),
		"trailing":     append(textPacket(0, "a", false), 0x01),
	}
	for name, packet := range invalid {
		if validInput(packet) {
			t.Errorf("%s: invalid stream accepted", name)
		}
	}
}
