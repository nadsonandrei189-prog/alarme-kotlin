#!/usr/bin/env python3
"""Gera os sons sintetizados do Alarme (originais, sem dono) em WAV.

Clima anime/game sem copiar tema nenhum: sininho de cristal, melodia
curta de caixinha de música, sino clássico, bip digital, pássaros e
chuva. Depois converta para OGG em app/src/main/res/raw/ com ffmpeg.
Os sons CC0 da Kenney (power-up, jingle NES, jingle de aço, três tons)
vêm prontos — fontes e licenças em SONS.md.
"""
import math
import os
import random
import struct
import wave

SR = 44100
OUT = os.path.join(os.path.dirname(__file__), "sons-sintetizados")


def save(name, samples):
    os.makedirs(OUT, exist_ok=True)
    peak = max(1e-9, max(abs(s) for s in samples))
    gain = 0.89 / peak
    path = os.path.join(OUT, name + ".wav")
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        frames = b"".join(
            struct.pack("<h", int(max(-1.0, min(1.0, s * gain)) * 32767))
            for s in samples
        )
        w.writeframes(frames)
    print(name, round(len(samples) / SR, 2), "s")


def tone(freq, start, dur, total, amp=1.0, decay=3.0, harmonics=(1.0,)):
    out = [0.0] * int(total * SR)
    s0 = int(start * SR)
    n = int(dur * SR)
    for i in range(n):
        if s0 + i >= len(out):
            break
        t = i / SR
        env = math.exp(-decay * t) * min(1.0, t / 0.005)
        v = 0.0
        for h, ha in enumerate(harmonics, start=1):
            v += ha * math.sin(2 * math.pi * freq * h * t)
        out[s0 + i] += amp * env * v
    return out


def mix(*tracks):
    n = max(len(t) for t in tracks)
    out = [0.0] * n
    for t in tracks:
        for i, v in enumerate(t):
            out[i] += v
    return out


def loop_smooth(samples, fade=0.25):
    """Cruza fim com começo para o loop não estalar (chuva/pássaros)."""
    n = int(fade * SR)
    out = samples[:]
    for i in range(n):
        t = i / n
        out[i] = samples[i] * t + samples[len(samples) - n + i] * (1 - t)
    return out[: len(samples) - n]


# Sino clássico: parciais de sino, três badaladas.
def sino():
    tracks = []
    for start in (0.0, 1.2, 2.4):
        for ratio, amp, dec in ((1.0, 1.0, 2.2), (2.02, 0.55, 3.0),
                                (2.74, 0.35, 4.0), (3.76, 0.2, 5.0),
                                (5.4, 0.1, 6.0)):
            tracks.append(tone(660 * ratio, start, 1.6, 3.6, amp, dec))
    return mix(*tracks)


# Sininho de cristal: arpejo pentatônico subindo, caixinha de música.
def cristal():
    notes = [523.25, 659.25, 783.99, 1046.5, 1318.5, 1567.98]
    tracks = [
        tone(f, i * 0.22, 1.4, 3.2, 0.8, 3.2, harmonics=(1.0, 0.25, 0.08))
        for i, f in enumerate(notes)
    ]
    tracks.append(tone(1046.5, 1.55, 1.5, 3.2, 0.5, 2.6,
                       harmonics=(1.0, 0.25, 0.08)))
    return mix(*tracks)


# Amanhecer: melodia curta original em caixinha de música + base suave.
def amanhecer():
    melody = [(659.25, 0.0), (783.99, 0.4), (880.0, 0.8), (783.99, 1.2),
              (659.25, 1.6), (587.33, 2.0), (659.25, 2.4), (1046.5, 2.9)]
    tracks = [
        tone(f, s, 1.2, 4.0, 0.85, 2.8, harmonics=(1.0, 0.3, 0.1))
        for f, s in melody
    ]
    for f in (261.63, 329.63, 392.0):
        tracks.append(tone(f, 0.0, 4.0, 4.0, 0.12, 0.55))
    return mix(*tracks)


# Bip digital: três bipes, pausa, repete no loop.
def bip():
    tracks = []
    for start in (0.0, 0.32, 0.64, 1.28, 1.6, 1.92):
        tracks.append(tone(1046.5, start, 0.2, 2.4, 0.9, 1.2,
                           harmonics=(1.0, 0.18)))
    return mix(*tracks)


# Pássaros: gorjeios sintetizados com varredura de frequência.
def passaros():
    rng = random.Random(42)
    total = 4.25
    out = [0.0] * int(total * SR)
    t = 0.15
    while t < total - 0.5:
        base = rng.uniform(2600, 3400)
        dur = rng.uniform(0.12, 0.22)
        s0 = int(t * SR)
        n = int(dur * SR)
        phase = 0.0
        for i in range(n):
            u = i / n
            freq = base * (1 + 0.35 * math.sin(u * math.pi))
            phase += 2 * math.pi * freq / SR
            env = math.sin(u * math.pi) ** 2
            if s0 + i < len(out):
                out[s0 + i] += 0.55 * env * math.sin(phase)
        t += dur + rng.uniform(0.12, 0.45)
    return loop_smooth(out)


# Chuva: ruído marrom filtrado + gotas.
def chuva():
    rng = random.Random(7)
    total = 4.25
    out = []
    brown = 0.0
    lp = 0.0
    for _ in range(int(total * SR)):
        white = rng.uniform(-1, 1)
        brown = (brown + 0.02 * white) / 1.02
        lp += 0.08 * (brown * 3.5 - lp)
        out.append(lp * 1.6)
    for _ in range(46):
        start = rng.uniform(0, total - 0.2)
        freq = rng.uniform(1400, 2400)
        drop = tone(freq, start, 0.09, total, rng.uniform(0.10, 0.22), 26.0)
        out = [a + b for a, b in zip(out, drop)]
    return loop_smooth(out)


if __name__ == "__main__":
    save("snd_sino", sino())
    save("snd_cristal", cristal())
    save("snd_amanhecer", amanhecer())
    save("snd_bip", bip())
    save("snd_passaros", passaros())
    save("snd_chuva", chuva())
