import { PALETTES } from './palette.ts'

const TAU = Math.PI * 2
let gradientCache: { key: string; sky: CanvasGradient; sea: CanvasGradient } | null = null

export function paintScene(ctx: CanvasRenderingContext2D, w: number, h: number, dark: boolean, t: number) {
  const p = PALETTES[dark ? 'dark' : 'light']
  const X = (v: number) => v * w
  const Y = (v: number) => v * h

  const key = `${w}x${h}:${dark ? 1 : 0}`
  if (!gradientCache || gradientCache.key !== key) {
    const sky = ctx.createLinearGradient(0, 0, 0, h * .45)
    sky.addColorStop(0, p.sky[0]); sky.addColorStop(1, p.sky[1])
    const sea = ctx.createLinearGradient(0, h * .4, 0, h)
    sea.addColorStop(0, p.sea); sea.addColorStop(1, p.seaDeep)
    gradientCache = { key, sky, sea }
  }
  ctx.fillStyle = gradientCache.sky; ctx.fillRect(0, 0, w, h * .45)
  ctx.fillStyle = gradientCache.sea; ctx.fillRect(0, h * .4, w, h * .6)

  if (dark) {
    ctx.fillStyle = p.star
    for (let i = 0; i < 70; i++) {
      ctx.globalAlpha = .3 + .7 * Math.abs(Math.sin(i * 1.7 + t * .9))
      ctx.fillRect(X((i * 137.5 % 1000) / 1000), Y((i * 61.8 % 400) / 1000), 1.6, 1.6)
    }
    ctx.globalAlpha = 1
    const st = (t % 23) / 23
    if (st < .04) {
      const sx = X(.15 + st * 25 * .5), sy = Y(.05 + st * 25 * .12)
      ctx.strokeStyle = 'rgba(255,255,240,.7)'; ctx.lineWidth = 1.4
      ctx.beginPath(); ctx.moveTo(sx - 30, sy - 8); ctx.lineTo(sx, sy); ctx.stroke()
    }
  }

  ctx.beginPath(); ctx.arc(X(.86), Y(.14), 26, 0, TAU)
  ctx.fillStyle = dark ? p.moon : p.sun; ctx.fill()
  if (dark) { ctx.beginPath(); ctx.arc(X(.86) - 9, Y(.14) - 6, 22, 0, TAU); ctx.fillStyle = p.sky[0]; ctx.fill() }

  ctx.fillStyle = p.cloud
  for (const [cx, cy, r, sp] of [[.12, .13, 60, .05], [.45, .09, 80, .04], [.72, .18, 50, .06]] as const) {
    const ox = Math.sin(t * sp) * .02
    ctx.beginPath()
    ctx.ellipse(X(cx + ox), Y(cy), r, r * .32, 0, 0, TAU)
    ctx.ellipse(X(cx + ox) + r * .55, Y(cy) + 4, r * .6, r * .26, 0, 0, TAU)
    ctx.fill()
  }

  if (!dark) {
    const bt = (t % 18) / 18
    if (bt < .35) {
      const bx = X(.05 + bt * 2.2), by = Y(.12 + Math.sin(bt * 9) * .015)
      ctx.strokeStyle = p.bird; ctx.lineWidth = 2; ctx.lineCap = 'round'
      const flap = Math.sin(t * 8) * 5
      ctx.beginPath(); ctx.moveTo(bx - 8, by); ctx.quadraticCurveTo(bx - 3, by - 6 - flap, bx, by)
      ctx.quadraticCurveTo(bx + 3, by - 6 - flap, bx + 8, by); ctx.stroke()
    }
  }

  ctx.strokeStyle = p.wave; ctx.lineWidth = 2
  for (let r = 0; r < 3; r++) {
    ctx.beginPath()
    for (let x = 0; x <= w; x += 14) {
      const y = h * (.55 + r * .14) + Math.sin(x * .02 + t * 1.4 + r * 2) * 4
      x ? ctx.lineTo(x, y) : ctx.moveTo(x, y)
    }
    ctx.stroke()
  }

  const buoyY = Y(.88) + Math.sin(t * 1.8) * 4
  ctx.fillStyle = p.buoy
  ctx.beginPath(); ctx.arc(X(.30), buoyY, 6, Math.PI, 0); ctx.fill()
  ctx.fillRect(X(.30) - 2, buoyY - 12, 4, 12)

  ctx.beginPath(); ctx.ellipse(X(.5), Y(.56), X(.33), Y(.17), 0, 0, TAU); ctx.fillStyle = 'rgba(0,40,60,.12)'; ctx.fill()
  ctx.beginPath(); ctx.ellipse(X(.5), Y(.54), X(.33), Y(.16), 0, 0, TAU); ctx.fillStyle = p.sand; ctx.fill()
  ctx.beginPath(); ctx.ellipse(X(.5), Y(.52), X(.28), Y(.125), 0, 0, TAU); ctx.fillStyle = p.grass; ctx.fill()

  ctx.strokeStyle = dark ? 'rgba(160,200,220,.16)' : 'rgba(255,255,255,.55)'; ctx.lineWidth = 1.6
  for (let i = 0; i < 3; i++) {
    const st = ((t * .22 + i / 3) % 1)
    ctx.globalAlpha = (1 - st) * .55
    ctx.beginPath(); ctx.ellipse(X(.5), Y(.55), X(.33 + st * .045), Y(.165 + st * .028), 0, 0, TAU); ctx.stroke()
  }
  ctx.globalAlpha = 1

  ctx.beginPath()
  ctx.moveTo(X(.40), Y(.52)); ctx.quadraticCurveTo(X(.47), Y(.33), X(.56), Y(.36))
  ctx.quadraticCurveTo(X(.63), Y(.40), X(.65), Y(.52)); ctx.closePath()
  ctx.fillStyle = p.hill; ctx.fill()

  ctx.beginPath(); ctx.arc(X(.635), Y(.38), 16, 0, TAU); ctx.fillStyle = p.rock; ctx.fill()
  ctx.beginPath(); ctx.arc(X(.635), Y(.40), 8, Math.PI, 0); ctx.fillStyle = p.cave; ctx.fill()

  ctx.beginPath(); ctx.arc(X(.50), Y(.335), 14, Math.PI, 0); ctx.fillStyle = p.dome; ctx.fill()
  ctx.fillStyle = p.domeBase; ctx.fillRect(X(.50) - 16, Y(.335), 32, 7)
  ctx.strokeStyle = p.scope; ctx.lineWidth = 2
  ctx.beginPath(); ctx.moveTo(X(.50), Y(.335))
  ctx.lineTo(X(.50) + Math.cos(t * .5) * 15, Y(.335) - Math.sin(t * .5) * 14); ctx.stroke()

  const trees: [number, number][] = [[.22, .45], [.26, .42], [.19, .52], [.28, .55], [.23, .60], [.31, .50], [.17, .45]]
  trees.forEach(([x, y], i) => {
    const sway = Math.sin(t * 1.2 + i * 1.4) * .04
    ctx.save(); ctx.translate(X(x), Y(y) + 11); ctx.rotate(sway)
    ctx.fillStyle = i % 2 ? p.tree : p.treeD
    ctx.beginPath(); ctx.moveTo(0, -25); ctx.lineTo(-9, -7); ctx.lineTo(9, -7); ctx.closePath(); ctx.fill()
    ctx.restore()
    ctx.fillStyle = p.trunk; ctx.fillRect(X(x) - 2, Y(y) + 4, 4, 7)
  })

  const houses: [number, number][] = [[.47, .60], [.54, .54], [.44, .67]]
  houses.forEach(([x, y], i) => {
    ctx.fillStyle = p.house; ctx.fillRect(X(x) - 11, Y(y) - 9, 22, 15)
    ctx.fillStyle = p.roof
    ctx.beginPath(); ctx.moveTo(X(x) - 14, Y(y) - 9); ctx.lineTo(X(x), Y(y) - 19); ctx.lineTo(X(x) + 14, Y(y) - 9); ctx.closePath(); ctx.fill()
    const glow = dark ? .75 + Math.sin(t * 3 + i * 2.1) * .25 : 1
    ctx.globalAlpha = glow; ctx.fillStyle = p.window; ctx.fillRect(X(x) - 3, Y(y) - 3, 6, 6); ctx.globalAlpha = 1
  })

  const cx0 = X(.54), cy0 = Y(.54) - 20
  for (let i = 0; i < 3; i++) {
    const st = ((t * .12 + i / 3) % 1)
    ctx.globalAlpha = (1 - st) * .5
    ctx.fillStyle = p.smoke
    ctx.beginPath(); ctx.arc(cx0 + Math.sin(t + i * 2) * 4 * st, cy0 - st * 30, 3 + st * 5, 0, TAU); ctx.fill()
  }
  ctx.globalAlpha = 1

  const lx = X(.82), ly = Y(.47)
  ctx.fillStyle = p.lighthouse[0]; ctx.fillRect(lx - 8, ly - 34, 16, 38)
  ctx.fillStyle = '#fff'; ctx.fillRect(lx - 8, ly - 24, 16, 7); ctx.fillRect(lx - 8, ly - 12, 16, 7)
  ctx.fillStyle = p.lighthouse[1]; ctx.fillRect(lx - 10, ly - 42, 20, 9)
  ctx.beginPath(); ctx.arc(lx, ly - 46, 5, 0, TAU)
  ctx.fillStyle = dark ? '#ffe9b0' : '#8a867c'; ctx.fill()
  if (dark) {
    const a = t * .7; ctx.fillStyle = p.beam
    ctx.beginPath(); ctx.moveTo(lx, ly - 46); ctx.arc(lx, ly - 46, 150, a - .12, a + .12); ctx.closePath(); ctx.fill()
    ctx.beginPath(); ctx.moveTo(lx, ly - 46); ctx.arc(lx, ly - 46, 150, a + Math.PI - .12, a + Math.PI + .12); ctx.closePath(); ctx.fill()
  }

  const dx = X(.68), dy = Y(.74)
  ctx.fillStyle = p.dockWood; ctx.fillRect(dx - 46, dy, 100, 10)
  for (let i = 0; i < 5; i++) ctx.fillRect(dx - 42 + i * 21, dy + 8, 4, 14)
  ;([['#e05d5d', -38], ['#4e9cd8', -12], ['#9bc53d', 14]] as const).forEach(([c, o], i) => {
    ctx.fillStyle = c; ctx.fillRect(dx + o, dy - 14 - (i % 2) * 10, 26, 14)
    ctx.strokeStyle = 'rgba(0,0,0,.2)'; ctx.strokeRect(dx + o, dy - 14 - (i % 2) * 10, 26, 14)
  })

  const bx = X(.78) + Math.sin(t * .8) * 6
  const by = Y(.80) + Math.sin(t * 1.6 + 1) * 2
  ctx.save(); ctx.translate(bx, by); ctx.rotate(Math.sin(t * 1.6) * .04)
  ctx.fillStyle = p.boat
  ctx.beginPath(); ctx.moveTo(-18, 0); ctx.lineTo(18, 0); ctx.lineTo(12, 9); ctx.lineTo(-12, 9); ctx.closePath(); ctx.fill()
  ctx.strokeStyle = p.boat; ctx.lineWidth = 2
  ctx.beginPath(); ctx.moveTo(0, 0); ctx.lineTo(0, -16); ctx.stroke()
  ctx.fillStyle = p.sail
  ctx.beginPath(); ctx.moveTo(1, -15); ctx.lineTo(13, -3); ctx.lineTo(1, -3); ctx.closePath(); ctx.fill()
  ctx.restore()
}
