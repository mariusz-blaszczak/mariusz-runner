#!/usr/bin/env python3
"""Generuje dźwięki aplikacji: P3 „Dzwonek” (pauza, wznowienie, nadal pauza) i K5 „Gong” (koniec)."""
import math, pathlib, struct, wave

RATE = 44100
OUT = pathlib.Path(__file__).parent.parent / "app/src/main/res/raw"
PARTIALS = [(1, 1, 1), (2.01, .5, .7), (2.76, .35, .5), (5.4, .15, .25)]

def render(name, notes):
    buf = [0.0] * int(RATE * (max(t + d for t, _, d, _ in notes) + .05))
    for start, freq, length, vol in notes:
        for mult, gain, decay in PARTIALS:
            dur, peak = length * decay, vol * gain
            for i in range(int(dur * RATE)):
                t = i / RATE
                env = peak * t / .008 if t < .008 else peak * (.0005 / peak) ** ((t - .008) / (dur - .008))
                buf[int(start * RATE) + i] += env * math.sin(2 * math.pi * freq * mult * t)
    top = max(map(abs, buf))
    with wave.open(str(OUT / f"{name}.wav"), "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(RATE)
        w.writeframes(b"".join(struct.pack("<h", int(s / top * 31000)) for s in buf))

render("pause", [(0, 1319, .8, .6), (.2, 988, .8, .6)])
render("resume", [(0, 988, .8, .6), (.2, 1319, .8, .6)])
render("still", [(0, 1760, .4, .6), (.15, 1760, .4, .6), (.3, 1760, .4, .6)])
render("end", [(0, 220, 3, .7), (0, 331, 2.6, .4), (0, 587, 1.8, .3)])
