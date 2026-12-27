package com.mapcreator.exporters

/** Código C que acompaña a los datos: reemplaza map.h y map.c de CONTRAATAQUE conservando todas sus funciones. */
internal object ContraataqueCode {
    fun header(w: Int, h: Int, cell: String) = """/* map.h - generado por PS1 & PS2 MAP CREATOR para CONTRAATAQUE. Reemplaza al map.h original. */
#ifndef MAP_H_INC
#define MAP_H_INC
#include "gfx.h"

/* grilla para los caminos de los bots (la forma real del mapa esta en map.c) */
#define MAP_W $w
#define MAP_H $h
#define CELL $cell

enum { T_FLOOR = 0, T_WALL = 1, T_CRATE = 2 };

void map_init(void);
int map_tile(int cx, int cz);
int map_walkable(int cx, int cz);
void map_collide(vec3 *pos, float radius);
float map_ground(vec3 pos, float radius);
float map_ray(vec3 from, vec3 dir, float maxd);
int map_los(vec3 a, vec3 b);
int map_visible(vec3 eye, vec3 p, float r);
void map_draw(const camera_t *cam);
int map_spawn_count(int team);
vec3 map_spawn(int team, int idx);
int map_free_count(void);
int map_free_cell(int i);
void map_bfs(int goal, uint16_t *dist);
void map_draw_radar_fit(float x, float y, float *s);
/* ajusta la escala que usa game.c para que el radar mida siempre lo mismo */
#define map_draw_radar(x, y, s) map_draw_radar_fit((x), (y), &(s))

#endif
"""

    const val BODY = """
/* ------------------------------------------------------------------ */
/* Motor del mapa: dibujo, choques, disparos y caminos                 */
/* ------------------------------------------------------------------ */
#define STEP 0.42f          /* escalon que se sube caminando */
#define BODY_H 1.7f
#define EDGE 0.45f          /* margen con el borde del mapa */

static vec3 verts[N_VERTS + 1];
static vec3 fnorm[N_FLAT + 1];
static gfx_tex_t mtex[N_TEX + 1];

void map_init(void)
{
    int i;
    for (i = 0; i < N_VERTS; i++)
        verts[i] = v3(M_V[i][0] * (1.0f / 256.0f), M_V[i][1] * (1.0f / 256.0f), M_V[i][2] * (1.0f / 256.0f));
    for (i = 0; i < N_FLAT; i++)
        fnorm[i] = v3(M_FN[i][0] * (1.0f / 127.0f), M_FN[i][1] * (1.0f / 127.0f), M_FN[i][2] * (1.0f / 127.0f));
}

int map_tile(int cx, int cz)
{
    if (cx < 0 || cz < 0 || cx >= MAP_W || cz >= MAP_H) return T_WALL;
    return M_TILES[cz][cx] == '#' ? T_WALL : T_FLOOR;
}
/* Un soldado puede quedar parado al borde de una celda ocupada. Por eso se admite cualquiera:
 * map_bfs les da una distancia enorme, asi se sale de ellas pero nunca se entra. */
int map_walkable(int cx, int cz) { return cx >= 0 && cz >= 0 && cx < MAP_W && cz < MAP_H; }

/* altura de la parte de arriba de un solido en un punto local */
static inline float top_at(const solid_t *s, float lz)
{
    float t;
    if (s->y1 == s->y2) return s->y1;
    t = (lz + s->hz) / (2.0f * s->hz);
    if (t < 0) t = 0;
    if (t > 1) t = 1;
    return s->y1 + (s->y2 - s->y1) * t;
}

static float terrain(float x, float z)
{
#if TER_W > 1
    float gx = x * (1.0f / TER_S), gz = z * (1.0f / TER_S), a, b;
    int ix = (int)gx, iz = (int)gz;
    if (gx < 0 || gz < 0 || ix >= TER_W - 1 || iz >= TER_H - 1) return 0.0f;
    gx -= ix; gz -= iz;
    a = M_TER[iz * TER_W + ix] + (M_TER[iz * TER_W + ix + 1] - M_TER[iz * TER_W + ix]) * gx;
    b = M_TER[(iz + 1) * TER_W + ix] + (M_TER[(iz + 1) * TER_W + ix + 1] - M_TER[(iz + 1) * TER_W + ix]) * gx;
    return (a + (b - a) * gz) * 0.01f;
#else
    (void)x; (void)z;
    return 0.0f;
#endif
}

static inline int bucket(float v, int n)
{
    int b = v < 0 ? 0 : (int)(v * (1.0f / BUCKET));
    return b >= n ? n - 1 : b;
}

void map_collide(vec3 *pos, float r)
{
    int it, i, b;
    for (it = 0; it < 3; it++) {
        int moved = 0;
        if (pos->x < EDGE_X0 + EDGE) pos->x = EDGE_X0 + EDGE;
        if (pos->x > EDGE_X1 - EDGE) pos->x = EDGE_X1 - EDGE;
        if (pos->z < EDGE_Z0 + EDGE) pos->z = EDGE_Z0 + EDGE;
        if (pos->z > EDGE_Z1 - EDGE) pos->z = EDGE_Z1 - EDGE;
        /* las listas ya incluyen un margen: alcanza con mirar un solo sector */
        b = bucket(pos->z, BUCK_H) * BUCK_W + bucket(pos->x, BUCK_W);
        for (i = M_BS[b]; i < M_BS[b + 1]; i++) {
            const solid_t *s = &M_SOL[M_BL[i]];
            float dx = pos->x - s->cx, dz = pos->z - s->cz;
            float lx = dx * s->sz - dz * s->sx, lz = dx * s->sx + dz * s->sz, px, pz, ex, ez, d2;
            if (s->y0 >= pos->y + BODY_H) continue;
            px = lx < -s->hx ? -s->hx : (lx > s->hx ? s->hx : lx);
            pz = lz < -s->hz ? -s->hz : (lz > s->hz ? s->hz : lz);
            if (top_at(s, pz) <= pos->y + STEP) continue;       /* se pisa o se sube */
            ex = lx - px; ez = lz - pz;
            d2 = ex * ex + ez * ez;
            if (d2 >= r * r) continue;
            if (d2 > 1e-8f) {
                float d = sqrtf(d2), k = (r - d) / d;
                ex *= k; ez *= k;
            } else {
                /* centro adentro: salir por el lado mas cercano */
                float a = s->hx - fabsf(lx), c = s->hz - fabsf(lz);
                ex = ez = 0;
                if (a < c) ex = lx < 0 ? -(a + r) : a + r;
                else ez = lz < 0 ? -(c + r) : c + r;
            }
            pos->x += ex * s->sz + ez * s->sx;
            pos->z += -ex * s->sx + ez * s->sz;
            moved = 1;
        }
        if (!moved) break;
    }
}

float map_ground(vec3 pos, float r)
{
    float g = terrain(pos.x, pos.z), k = r * 0.6f;
    int i, b = bucket(pos.z, BUCK_H) * BUCK_W + bucket(pos.x, BUCK_W);
    for (i = M_BS[b]; i < M_BS[b + 1]; i++) {
        const solid_t *s = &M_SOL[M_BL[i]];
        float dx = pos.x - s->cx, dz = pos.z - s->cz, t;
        float lx = dx * s->sz - dz * s->sx, lz = dx * s->sx + dz * s->sz;
        if (fabsf(lx) > s->hx + k || fabsf(lz) > s->hz + k) continue;
        t = top_at(s, lz);
        if (t <= pos.y + STEP && t > g) g = t;
    }
    return g;
}

/* recorta [t0,t1] con el plano p + d*t <= h */
static inline int slab(float p, float d, float h, float *t0, float *t1)
{
    if (fabsf(d) < 1e-7f) return p <= h;
    {
        float t = (h - p) / d;
        if (d > 0) { if (t < *t1) *t1 = t; }
        else if (t > *t0) *t0 = t;
    }
    return *t0 <= *t1;
}

float map_ray(vec3 from, vec3 dir, float maxd)
{
    float best = maxd, t = 0.0f;
    int guard = 0;
    if (TER_W > 1) {
        float a;
        for (a = 0.0f; a < best; a += 0.4f) {
            vec3 p = vadd(from, vscale(dir, a));
            if (p.y <= terrain(p.x, p.z)) { best = a; break; }
        }
    } else if (dir.y < -1e-6f) {
        float a = -from.y / dir.y;
        if (a >= 0 && a < best) best = a;
    }
    /* recorre solo los sectores que cruza el rayo */
    while (t < best && guard++ < 200) {
        float x = from.x + dir.x * (t + 0.001f), z = from.z + dir.z * (t + 0.001f), nx = 1e9f, nz = 1e9f;
        int bx, bz, i;
        if (x < 0 || z < 0 || x >= BUCK_W * BUCKET || z >= BUCK_H * BUCKET) {
            if (t > 0.0f) break;       /* salio del mapa */
            t += 0.5f;
            continue;
        }
        bx = (int)(x * (1.0f / BUCKET)); bz = (int)(z * (1.0f / BUCKET));
        for (i = M_BS[bz * BUCK_W + bx]; i < M_BS[bz * BUCK_W + bx + 1]; i++) {
            const solid_t *s = &M_SOL[M_BL[i]];
            float dx = from.x - s->cx, dz = from.z - s->cz, t0 = 0.0f, t1 = best;
            float lx = dx * s->sz - dz * s->sx, lz = dx * s->sx + dz * s->sz;
            float vx = dir.x * s->sz - dir.z * s->sx, vz = dir.x * s->sx + dir.z * s->sz;
            float m = (s->y2 - s->y1) / (2.0f * s->hz), c = (s->y1 + s->y2) * 0.5f;
            if (!slab(lx, vx, s->hx, &t0, &t1) || !slab(-lx, -vx, s->hx, &t0, &t1)) continue;
            if (!slab(lz, vz, s->hz, &t0, &t1) || !slab(-lz, -vz, s->hz, &t0, &t1)) continue;
            if (!slab(-from.y, -dir.y, -s->y0, &t0, &t1)) continue;
            if (!slab(from.y - m * lz, dir.y - m * vz, c, &t0, &t1)) continue;
            if (t0 < best) best = t0;
        }
        if (fabsf(dir.x) > 1e-7f) nx = ((dir.x > 0 ? bx + 1 : bx) * BUCKET - from.x) / dir.x;
        if (fabsf(dir.z) > 1e-7f) nz = ((dir.z > 0 ? bz + 1 : bz) * BUCKET - from.z) / dir.z;
        t = nx < nz ? (nx > t ? nx : t + 0.01f) : (nz > t ? nz : t + 0.01f);
    }
    return best;
}

int map_los(vec3 a, vec3 b)
{
    float dx = b.x - a.x, dz = b.z - a.z, t = 0.0f;
    int guard = 0;
    while (t < 1.0f && guard++ < 100) {
        float x = a.x + dx * t, z = a.z + dz * t, nx = 2.0f, nz = 2.0f;
        int bx = bucket(x + dx * 1e-4f, BUCK_W), bz = bucket(z + dz * 1e-4f, BUCK_H), i;
        for (i = M_BS[bz * BUCK_W + bx]; i < M_BS[bz * BUCK_W + bx + 1]; i++) {
            const solid_t *s = &M_SOL[M_BL[i]];
            float ox, oz, lx, lz, vx, vz, t0 = 0.0f, t1 = 1.0f;
            if (!s->tall) continue;
            ox = a.x - s->cx; oz = a.z - s->cz;
            lx = ox * s->sz - oz * s->sx; lz = ox * s->sx + oz * s->sz;
            vx = dx * s->sz - dz * s->sx; vz = dx * s->sx + dz * s->sz;
            if (slab(lx, vx, s->hx, &t0, &t1) && slab(-lx, -vx, s->hx, &t0, &t1) &&
                slab(lz, vz, s->hz, &t0, &t1) && slab(-lz, -vz, s->hz, &t0, &t1)) return 0;
        }
        if (fabsf(dx) > 1e-6f) nx = ((dx > 0 ? bx + 1 : bx) * BUCKET - a.x) / dx;
        if (fabsf(dz) > 1e-6f) nz = ((dz > 0 ? bz + 1 : bz) * BUCKET - a.z) / dz;
        if (nx > nz) nx = nz;
        t = nx > t ? nx : t + 0.01f;
    }
    return 1;
}

int map_visible(vec3 eye, vec3 p, float r)
{
    float dx = p.x - eye.x, dz = p.z - eye.z, d = sqrtf(dx * dx + dz * dz), px, pz;
    int i;
    if (eye.y > 2.0f || p.y > 1.0f || d < 3.0f) return 1;
    px = -dz / d * r; pz = dx / d * r;
    for (i = -2; i <= 2; i++)
        if (map_los(eye, v3(p.x + px * i * 0.5f, 0, p.z + pz * i * 0.5f))) return 1;
    return 0;
}

void map_draw(const camera_t *cam)
{
    static vec3 vc[MAX_BV + 1];
    xform id = xf_identity(), cm = gfx_to_camera(&id);
    int i, k;
    for (i = 0; i < N_BATCH; i++) {
        const batch_t *b = &M_B[i];
        vec3 c = v3(b->x, b->y, b->z);
        float dx = b->x - cam->pos.x, dz = b->z - cam->pos.z, far = b->small ? 34.0f : 70.0f;
        if (dx * dx + dz * dz > (far + b->r) * (far + b->r)) continue;
        if (!gfx_sphere_visible(c, b->r)) continue;
        if (b->small && !map_visible(cam->pos, v3(b->x, 0, b->z), b->r)) continue;
        if (b->tex >= 0) {
            gfx_tex_t *t = &mtex[b->tex];
            if (!t->pix) {
                t->pix = M_TEX[b->tex];
                t->w = t->h = TEX_S;
                t->linear = 1;
                gfx_tex_upload(t);
            }
            if (t->hw) {
                for (k = 0; k < b->nv; k++) vc[k] = xf_apply(&cm, verts[b->v0 + k]);
                gfx_mesh_cam_tex(vc, b->nv, M_I + b->i0 * 3, M_UV + b->i0 * 6, t, b->nt);
            }
        } else
            gfx_mesh(&id, verts + b->v0, b->nv, M_I + b->i0 * 3, fnorm + b->f0, M_FC + b->f0, b->nt);
    }
}

int map_spawn_count(int team) { return team ? N_SP1 : N_SP0; }
vec3 map_spawn(int team, int idx)
{
    int c = team ? M_SP1[idx % N_SP1] : M_SP0[idx % N_SP0];
    return v3((c % MAP_W + 0.5f) * CELL, 0.0f, (c / MAP_W + 0.5f) * CELL);
}
int map_free_count(void) { return N_FREE; }
int map_free_cell(int i) { return M_FREE[i % N_FREE]; }

void map_bfs(int goal, uint16_t *dist)
{
    static int queue[MAP_W * MAP_H];
    int qh = 0, qt = 0, i, pass;
    for (i = 0; i < MAP_W * MAP_H; i++) dist[i] = 0xffff;
    if (goal < 0 || goal >= MAP_W * MAP_H || map_tile(goal % MAP_W, goal / MAP_W) != T_FLOOR) return;
    dist[goal] = 0;
    queue[qt++] = goal;
    for (pass = 0; pass < 2; pass++) {
        if (pass) {                 /* 2: desde el suelo libre hacia las celdas ocupadas */
            qh = qt = 0;
            for (i = 0; i < MAP_W * MAP_H; i++) if (dist[i] != 0xffff) queue[qt++] = i;
        }
        while (qh < qt) {
            static const int DX[4] = { 1, -1, 0, 0 }, DZ[4] = { 0, 0, 1, -1 };
            int c = queue[qh++], cx = c % MAP_W, cz = c / MAP_W, k, d = dist[c] + 1;
            if (pass && d < 0x4000) d = 0x4000;
            for (k = 0; k < 4; k++) {
                int nx = cx + DX[k], nz = cz + DZ[k], n = nz * MAP_W + nx;
                if (!map_walkable(nx, nz) || dist[n] != 0xffff) continue;
                if (!pass && M_TILES[nz][nx] == '#') continue;
                dist[n] = (uint16_t)d;
                queue[qt++] = n;
            }
        }
    }
}

void map_draw_radar_fit(float x, float y, float *s)
{
    int cx, cz;
    *s = 96.0f / (MAP_W > MAP_H ? MAP_W : MAP_H);
    gfx_rect(x - 2, y - 2, x + MAP_W * *s + 2, y + MAP_H * *s + 2, RGB(0, 0, 0), 0x50);
    for (cz = 0; cz < MAP_H; cz++) {
        cx = 0;
        while (cx < MAP_W) {
            int t = map_tile(cx, cz), st = cx;
            if (t == T_FLOOR) { cx++; continue; }
            while (cx < MAP_W && map_tile(cx, cz) == t) cx++;
            gfx_rect(x + st * *s, y + cz * *s, x + cx * *s, y + (cz + 1) * *s, RGB(150, 150, 140), 0x70);
        }
    }
}
"""
}
