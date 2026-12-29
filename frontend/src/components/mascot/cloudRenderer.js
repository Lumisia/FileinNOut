import meshUrl from '@/assets/images/sidebar-cloud.bin?url'

import heroUrl from '@/assets/sky/hero-cloud.bin?url'

// The intro cloud's vertex colours include the soft lighting and notebook shadows.
// Keep the same orthographic bounds as the fallback, so loading 3D never shifts the logo.
const vertexSource = `
  attribute vec4 position;
  attribute vec4 color;
  uniform vec4 gaze;
  uniform float eyeHeight;
  varying lowp vec4 tint;
  mat2 rotate(float angle) {
    float s = sin(angle), c = cos(angle);
    return mat2(c, s, -s, c);
  }
  void main() {
    vec3 bounds = vec3(2.125, 1.275, 1.275);
    vec3 p = position.xyz * bounds;
    if (position.w > 0.0) {
      // Both eyes are centred at y = 0.085 in model space.
      p.y = 0.085 + (p.y - 0.085) * eyeHeight;
      p.xy += gaze.zw * vec2(0.15, -0.10);
      p.z += gaze.w * 0.055 - gaze.z * position.x * 0.22;
    }
    p.xy = rotate(-gaze.x * 0.024) * p.xy;
    p.yz = rotate(gaze.y * 0.14) * p.yz;
    p.xz = rotate(-gaze.x * 0.20) * p.xz;
    gl_Position = vec4(p.xy / bounds.xy, -p.z * 0.5, 1.);
    tint = color;
  }
`
const fragmentSource = `
  varying lowp vec4 tint;
  void main() { gl_FragColor = tint; }
`

export async function loadCloud(signal, hero = false) {
  const response = await fetch(hero ? heroUrl : meshUrl, { signal })
  if (!response.ok) throw new Error('구름 모델을 불러오지 못했습니다.')
  return response.arrayBuffer()
}

export function createCloudRenderer(gl, data, hero = false) {
  // Little endian: vertex count (u32), interleaved xyz + eye flag (i8) and
  // RGBA (u8), then triangle indices (u16). The translucent arm is last.
  const vertexCount = new DataView(data).getUint32(0, true)
  // The account artwork needs 16-bit positions to keep the small eyes smooth.
  const stride = hero ? 12 : 8
  const vertices = new Uint8Array(data, 4, vertexCount * stride)
  const indices = new Uint16Array(data, 4 + vertices.byteLength)
  const program = gl.createProgram()
  for (const [type, src] of [
    [gl.VERTEX_SHADER, vertexSource],
    [gl.FRAGMENT_SHADER, fragmentSource],
  ]) {
    const shader = gl.createShader(type)
    gl.shaderSource(shader, src)
    gl.compileShader(shader)
    gl.attachShader(program, shader)
    gl.deleteShader(shader)
  }
  gl.linkProgram(program)
  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) {
    gl.deleteProgram(program)
    throw new Error('구름 셰이더를 시작하지 못했습니다.')
  }
  gl.useProgram(program)
  const gaze = gl.getUniformLocation(program, 'gaze')
  const eyeHeight = gl.getUniformLocation(program, 'eyeHeight')
  gl.uniform1f(eyeHeight, 1)
  function upload(target, bytes) {
    const buffer = gl.createBuffer()
    gl.bindBuffer(target, buffer)
    gl.bufferData(target, bytes, gl.STATIC_DRAW)
    return buffer
  }
  const mesh = upload(gl.ARRAY_BUFFER, vertices)
  const faces = upload(gl.ELEMENT_ARRAY_BUFFER, indices)
  for (const [name, type, offset] of [
    ['position', hero ? gl.SHORT : gl.BYTE, 0],
    ['color', gl.UNSIGNED_BYTE, stride - 4],
  ]) {
    const loc = gl.getAttribLocation(program, name)
    gl.enableVertexAttribArray(loc)
    gl.vertexAttribPointer(loc, 4, type, true, stride, offset)
  }
  gl.enable(gl.DEPTH_TEST)
  gl.enable(gl.CULL_FACE)
  gl.enable(gl.BLEND)
  gl.blendFuncSeparate(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA, gl.ONE, gl.ONE_MINUS_SRC_ALPHA)
  return {
    setEyeHeight(height) {
      gl.uniform1f(eyeHeight, height)
    },
    draw(x, y, eyeX, eyeY) {
      gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT)
      gl.uniform4f(gaze, x, y, eyeX, eyeY)
      gl.drawElements(gl.TRIANGLES, indices.length, gl.UNSIGNED_SHORT, 0)
    },
    dispose() {
      gl.useProgram(null)
      gl.deleteProgram(program)
      gl.deleteBuffer(mesh)
      gl.deleteBuffer(faces)
    },
  }
}
