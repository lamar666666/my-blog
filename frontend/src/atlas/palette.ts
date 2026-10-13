export const CATEGORY_COLORS = ['#4caf7d', '#e8a94e', '#8a7bd8', '#e05d5d', '#4e9cd8', '#9bc53d', '#d87fb0', '#5cc3c0']

export interface Palette {
  sky: [string, string]
  sea: string
  seaDeep: string
  wave: string
  sand: string
  grass: string
  grassD: string
  hill: string
  rock: string
  cave: string
  tree: string
  treeD: string
  trunk: string
  house: string
  roof: string
  window: string
  lighthouse: [string, string]
  dome: string
  domeBase: string
  scope: string
  dockWood: string
  boat: string
  sail: string
  cloud: string
  star: string
  beam: string
  moon: string
  sun: string
  smoke: string
  buoy: string
  bird: string
}

export const PALETTES: Record<'light' | 'dark', Palette> = {
  light: {
    sky: ['#c9ecf0', '#e8f6f0'], sea: '#8fc9d4', seaDeep: '#6db3c6', wave: 'rgba(255,255,255,.5)',
    sand: '#f0e3b8', grass: '#a8d47c', grassD: '#8cc063', hill: '#9fb98a', rock: '#8d97a3', cave: 'rgba(20,20,30,.85)',
    tree: '#3f8f5f', treeD: '#2f7350', trunk: '#7a5c42', house: '#f4ead6', roof: '#d9835f', window: 'rgba(70,60,40,.9)',
    lighthouse: ['#e05d5d', '#fff'], dome: '#e8e4da', domeBase: '#b8b4aa', scope: '#8a867c',
    dockWood: '#8a6f52', boat: '#6e4f3a', sail: 'rgba(255,255,255,.85)', cloud: 'rgba(255,255,255,.85)',
    star: 'rgba(255,255,255,0)', beam: 'rgba(255,240,170,0)', moon: '#e8ead0', sun: '#ffd97a',
    smoke: 'rgba(160,160,150,.35)', buoy: '#e05d5d', bird: '#4a5560'
  },
  dark: {
    sky: ['#0d1b2e', '#12243a'], sea: '#12283d', seaDeep: '#0b1a29', wave: 'rgba(160,200,220,.18)',
    sand: '#8f8568', grass: '#3d5a3a', grassD: '#2f4a2e', hill: '#4a5a48', rock: '#4a5560', cave: 'rgba(5,8,14,.9)',
    tree: '#2c5238', treeD: '#1f3d29', trunk: '#4a3b2c', house: '#5a5142', roof: '#6e4434', window: '#ffd97a',
    lighthouse: ['#a04040', '#ffe9b0'], dome: '#7a766c', domeBase: '#565249', scope: '#6a665c',
    dockWood: '#54432f', boat: '#46352a', sail: 'rgba(200,205,190,.7)', cloud: 'rgba(40,55,75,.6)',
    star: 'rgba(255,255,240,.9)', beam: 'rgba(255,240,170,.13)', moon: '#e8ead0', sun: '#ffd97a',
    smoke: 'rgba(120,125,120,.25)', buoy: '#b04848', bird: '#7a8894'
  }
}
