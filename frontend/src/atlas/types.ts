export interface AtlasArticle {
  slug: string
  title: string
  category?: string
  excerpt?: string
  cover?: string
  featured?: boolean
  views?: number
  publishedAt?: string | null
  readingMinutes?: number
}
export type Terrain = 'forest' | 'village' | 'lighthouse' | 'dock' | 'observatory' | 'mine' | 'meadow' | 'reef'
export interface AtlasCategory {
  key: string
  label: string
  color: string
  terrain: Terrain
}
export interface Marker {
  article: AtlasArticle
  category: AtlasCategory
  x: number
  y: number
}
export interface AtlasData {
  markers: Marker[]
  categories: AtlasCategory[]
  hiddenCount: number
}
