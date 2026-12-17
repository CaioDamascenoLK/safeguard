#!/usr/bin/env python3
"""Gera os ícones vetoriais do escudo em matriz de pontos (ícone do app e do widget).
Uso: python3 tools/gen-icons.py  (precisa de numpy e matplotlib)"""
import numpy as np
from matplotlib.path import Path

def bez(p0, p1, p2, p3, n=24):
    return [tuple((1-t)**3*np.array(p0) + 3*(1-t)**2*t*np.array(p1) + 3*(1-t)*t**2*np.array(p2) + t**3*np.array(p3))
            for t in np.linspace(0, 1, n)]

SHIELD = Path([(12, 2), (4, 5), (4, 11)] + bez((4, 11), (4, 16.25), (7.4, 21.15), (12, 22.35))
              + bez((12, 22.35), (16.6, 21.15), (20, 16.25), (20, 11)) + [(20, 5), (12, 2)])
CHECK = Path([(10.6, 16.2), (6.8, 12.4), (8.2, 11.0), (10.6, 13.4), (15.8, 8.2), (17.2, 9.6), (10.6, 16.2)])

def grid(cols, rows):
    g = np.zeros((rows, cols), int)
    for r in range(rows):
        for c in range(cols):
            x = 3.5 + (c + 0.5) * 17 / cols
            y = 1.6 + (r + 0.5) * 21.2 / rows
            if SHIELD.contains_point((x, y)) and not CHECK.contains_point((x, y)):
                g[r, c] = 1
    # tira pontos soltos (pontas com menos de 2 vizinhos)
    for _ in range(2):
        for r in range(rows):
            for c in range(cols):
                if g[r, c]:
                    n = sum(g[rr, cc] for rr, cc in ((r-1, c), (r+1, c), (r, c-1), (r, c+1))
                            if 0 <= rr < rows and 0 <= cc < cols)
                    if n < 2:
                        g[r, c] = 0
    rim = np.zeros_like(g)
    for r in range(rows):
        for c in range(cols):
            if g[r, c]:
                rim[r, c] = any(not (0 <= r+dr < rows and 0 <= c+dc < cols) or not g[r+dr, c+dc]
                                for dr in (-1, 0, 1) for dc in (-1, 0, 1))
    return g, rim

def circles(cells, ox, oy, step, rad):
    return "".join(f"M{ox+c*step+step/2-rad:.2f},{oy+r*step+step/2:.2f}a{rad:.2f},{rad:.2f} 0 1,0 {2*rad:.2f},0"
                   f"a{rad:.2f},{rad:.2f} 0 1,0 {-2*rad:.2f},0" for r, c in cells)

def vector(size, cols, rows, step, rad, color="#FF5DFFA0", dim_alpha="0.55"):
    g, rim = grid(cols, rows)
    ox, oy = size/2 - cols*step/2, size/2 - rows*step/2
    bright = [(r, c) for r in range(rows) for c in range(cols) if g[r, c] and rim[r, c]]
    dim = [(r, c) for r in range(rows) for c in range(cols) if g[r, c] and not rim[r, c]]
    return f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Gerado por tools/gen-icons.py: escudo em matriz de pontos -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{size}dp" android:height="{size}dp"
    android:viewportWidth="{size}" android:viewportHeight="{size}">
    <path android:fillColor="{color}" android:fillAlpha="{dim_alpha}" android:pathData="{circles(dim, ox, oy, step, rad)}" />
    <path android:fillColor="{color}" android:pathData="{circles(bright, ox, oy, step, rad)}" />
</vector>
'''

if __name__ == "__main__":
    res = "app/src/main/res/drawable/"
    open(res + "ic_launcher_fg.xml", "w").write(vector(108, 17, 19, 3.5, 1.3))
    open(res + "ic_shield_dots.xml", "w").write(vector(24, 13, 15, 1.55, 0.6))
    print("ícones gerados")
