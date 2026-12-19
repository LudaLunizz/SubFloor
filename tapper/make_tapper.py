#!/usr/bin/env python3
"""SubFloor PLA tapper: a Ø20 x 150 mm rod with a R10 dome at both ends (spare tip),
printed lying down on a 1.5 mm flat so the dome surface is made of walls, not top layers.
Writes SubFloor-Tapper.stl next to this file and checks the mesh is closed."""
import math, os, struct

D, L, FLAT, N, NDOME = 20.0, 150.0, 1.5, 96, 24  # mm; N = points per ring
R = D / 2

def profile():  # (x, r) along the axis, dome - cylinder - dome
    a = [(R - R * math.cos(t), R * math.sin(t)) for t in (math.pi / 2 * i / NDOME for i in range(1, NDOME + 1))]
    return a + [(L - x, r) for x, r in reversed(a)]

def ring(x, r):  # circle with the bottom clamped to the print flat (z = -R + FLAT)
    return [(x, r * math.cos(2 * math.pi * k / N), max(r * math.sin(2 * math.pi * k / N), -R + FLAT)) for k in range(N)]

def mesh():
    rings, tris = [ring(x, r) for x, r in profile()], []
    a, b = (0.0, 0.0, 0.0), (L, 0.0, 0.0)  # dome apexes on the axis
    for k in range(N):
        k2 = (k + 1) % N
        tris.append((a, rings[0][k2], rings[0][k]))
        tris.append((b, rings[-1][k], rings[-1][k2]))
        for i in range(len(rings) - 1):
            p, q = rings[i], rings[i + 1]
            tris += [(p[k], p[k2], q[k2]), (p[k], q[k2], q[k])]
    return tris

def check(tris):  # closed mesh: every edge used once each way; volume > 0
    edges = {}
    for t in tris:
        for i in range(3):
            e = (t[i], t[(i + 1) % 3]); edges[e] = edges.get(e, 0) + 1
    assert all(edges.get((b, a)) == n for (a, b), n in edges.items()), "mesh not closed"
    v = sum(a[0] * (b[1] * c[2] - b[2] * c[1]) - a[1] * (b[0] * c[2] - b[2] * c[0]) + a[2] * (b[0] * c[1] - b[1] * c[0]) for a, b, c in tris) / 6
    assert v > 0, "inside out"
    return v

def write(tris, path):
    with open(path, 'wb') as f:
        f.write(b'SubFloor tapper (c) 2026 LudaLunizz. All rights reserved.'.ljust(80, b' '))
        f.write(struct.pack('<I', len(tris)))
        for a, b, c in tris:
            u, w = [b[i] - a[i] for i in range(3)], [c[i] - a[i] for i in range(3)]
            n = (u[1] * w[2] - u[2] * w[1], u[2] * w[0] - u[0] * w[2], u[0] * w[1] - u[1] * w[0])
            m = math.sqrt(sum(x * x for x in n)) or 1
            f.write(struct.pack('<12fH', *(x / m for x in n), *a, *b, *c, 0))

if __name__ == '__main__':
    t = mesh(); v = check(t)
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'SubFloor-Tapper.stl')
    write(t, out)
    print(f'{out}: {len(t)} triangles, {v / 1000:.1f} cm3, {v / 1000 * 1.24:.0f} g PLA solid')
