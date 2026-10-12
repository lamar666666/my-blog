export interface Point { x: number; y: number }
export interface Rect { left: number; top: number; width: number; height: number }
export function tiltFromPoint(point: Point, rect: Rect) {
  const neutral = { rotateX: 0, rotateY: 0, glowX: 50, glowY: 50 }
  if (rect.width <= 0 || rect.height <= 0 || ![point.x,point.y,rect.left,rect.top,rect.width,rect.height].every(Number.isFinite)) return neutral
  const x = Math.max(0, Math.min(1, (point.x - rect.left) / rect.width))
  const y = Math.max(0, Math.min(1, (point.y - rect.top) / rect.height))
  return { rotateX: (0.5 - y) * 6 || 0, rotateY: (x - 0.5) * 6 || 0, glowX: x * 100, glowY: y * 100 }
}
