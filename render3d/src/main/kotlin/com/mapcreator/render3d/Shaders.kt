package com.mapcreator.render3d

/** Programas GLSL ES 3.00. */
object Shaders {
    const val MAX_LIGHTS = 4

    const val MESH_VS = """#version 300 es
precision highp float;
layout(location=0) in vec3 aPos;
layout(location=1) in vec3 aNrm;
layout(location=2) in vec2 aUv;
layout(location=3) in vec4 aCol;
uniform mat4 uMvp;
uniform mat4 uModel;
uniform mat3 uNrm;
uniform vec3 uUvA;
uniform vec3 uUvB;
uniform vec2 uSnap;
uniform float uAffine;
out vec3 vUv;
out vec3 vNrm;
out vec3 vWorld;
out vec4 vCol;
void main() {
  vec4 world = uModel * vec4(aPos, 1.0);
  vec4 clip = uMvp * vec4(aPos, 1.0);
  // Precision de vertices de PS1: redondea la posicion a pixeles enteros de baja resolucion.
  if (uSnap.x > 0.0 && clip.w > 0.0) clip.xy = floor(clip.xy / clip.w * uSnap + 0.5) / uSnap * clip.w;
  vec2 uv = vec2(dot(uUvA, vec3(aUv, 1.0)), dot(uUvB, vec3(aUv, 1.0)));
  // Texturizado afin: anula la correccion de perspectiva multiplicando por w y dividiendo despues.
  float k = mix(1.0, max(clip.w, 0.05), uAffine);
  vUv = vec3(uv * k, k);
  vNrm = uNrm * aNrm;
  vWorld = world.xyz;
  vCol = aCol;
  gl_Position = clip;
}
"""

    const val MESH_FS = """#version 300 es
precision highp float;
precision mediump sampler2D;
in vec3 vUv;
in vec3 vNrm;
in vec3 vWorld;
in vec4 vCol;
uniform sampler2D uTex;
uniform float uHasTex;
uniform vec4 uColor;
uniform int uShading;
uniform int uAlpha;
uniform vec3 uSunDir;
uniform vec3 uSunCol;
uniform vec3 uAmbient;
uniform vec3 uEye;
uniform vec4 uFog;
uniform vec2 uFogRange;
uniform vec4 uLightPos[4];
uniform vec3 uLightCol[4];
uniform vec4 uTint;
uniform float uDither;
out vec4 oCol;
void main() {
  vec4 c = uColor * vCol;
  if (uHasTex > 0.5) c *= texture(uTex, vUv.xy / vUv.z);
  if (uAlpha == 1 && c.a < 0.5) discard;
  if (uShading != 2) {
    vec3 n = uShading == 0 ? normalize(cross(dFdx(vWorld), dFdy(vWorld))) : normalize(vNrm);
    if (uShading == 1 && !gl_FrontFacing) n = -n;
    vec3 l = uAmbient + uSunCol * max(dot(n, uSunDir), 0.0);
    for (int i = 0; i < 4; i++) {
      if (uLightPos[i].w <= 0.0) continue;
      vec3 d = uLightPos[i].xyz - vWorld;
      float len = length(d);
      l += uLightCol[i] * max(1.0 - len / uLightPos[i].w, 0.0) * max(dot(n, d / max(len, 0.001)), 0.0);
    }
    c.rgb *= l;
  }
  if (uFog.a > 0.5) c.rgb = mix(c.rgb, uFog.rgb, clamp((distance(uEye, vWorld) - uFogRange.x) / max(uFogRange.y - uFogRange.x, 0.01), 0.0, 1.0));
  c.rgb = mix(c.rgb, uTint.rgb, uTint.a);
  if (uDither > 0.5) {
    int x = int(gl_FragCoord.x) & 3;
    int y = int(gl_FragCoord.y) & 3;
    int m[16] = int[16](0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5);
    c.rgb = floor(clamp(c.rgb, 0.0, 1.0) * 31.0 + float(m[y * 4 + x]) / 16.0) / 31.0;
  }
  oCol = vec4(clamp(c.rgb, 0.0, 1.0), uAlpha == 2 ? c.a : 1.0);
}
"""

    const val LINE_VS = """#version 300 es
precision highp float;
layout(location=0) in vec3 aPos;
layout(location=1) in vec4 aCol;
uniform mat4 uMvp;
out vec4 vCol;
void main() { vCol = aCol; gl_Position = uMvp * vec4(aPos, 1.0); }
"""

    const val LINE_FS = """#version 300 es
precision mediump float;
in vec4 vCol;
out vec4 oCol;
void main() { oCol = vCol; }
"""
}
