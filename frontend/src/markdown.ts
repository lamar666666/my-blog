import MarkdownIt from 'markdown-it'
import DOMPurify from 'dompurify'
import hljs from 'highlight.js/lib/core'
import javascript from 'highlight.js/lib/languages/javascript'
import typescript from 'highlight.js/lib/languages/typescript'
import java from 'highlight.js/lib/languages/java'
import json from 'highlight.js/lib/languages/json'
import sql from 'highlight.js/lib/languages/sql'
import bash from 'highlight.js/lib/languages/bash'
import xml from 'highlight.js/lib/languages/xml'
import css from 'highlight.js/lib/languages/css'
hljs.registerLanguage('javascript', javascript)
hljs.registerLanguage('typescript', typescript)
hljs.registerLanguage('java', java)
hljs.registerLanguage('json', json)
hljs.registerLanguage('sql', sql)
hljs.registerLanguage('bash', bash)
hljs.registerLanguage('xml', xml)
hljs.registerLanguage('css', css)

function toBase64(text: string) {
  const bytes = new TextEncoder().encode(text)
  let bin = ''
  for (const b of bytes) bin += String.fromCharCode(b)
  return btoa(bin)
}
function fromBase64(value: string) {
  const bin = atob(value)
  const bytes = Uint8Array.from(bin, c => c.charCodeAt(0))
  return new TextDecoder().decode(bytes)
}

const md = new MarkdownIt({ html: false, linkify: true, typographer: true, highlight(code, lang) { if (lang && hljs.getLanguage(lang)) return '<pre class="hljs"><code>' + hljs.highlight(code, { language: lang }).value + '</code></pre>'; return '' } })
const fence = md.renderer.rules.fence!.bind(md.renderer.rules)
md.renderer.rules.fence = (tokens, idx, opts, env, self) => {
  const t = tokens[idx]
  const parts = t.info.trim().split(/\s+/)
  const lang = parts[0]
  if (lang === 'mermaid') return '<div class="mermaid-diagram">' + md.utils.escapeHtml(t.content) + '</div>'
  // ```html run  或  ```demo：渲染成可在浏览器里直接运行的示例（沙箱 iframe）。
  if ((lang === 'html' || lang === 'demo') && parts.includes('run')) {
    return `<div class="run-demo" data-code="${toBase64(t.content)}"><div class="run-demo-head"><span class="run-demo-title">可运行示例</span><button type="button" class="run-demo-run">▶ 运行预览</button></div><div class="run-demo-stage"></div><pre class="run-demo-src"><code>${md.utils.escapeHtml(t.content)}</code></pre></div>`
  }
  return fence(tokens, idx, opts, env, self)
}
export function renderMarkdown(content: string) {
  return DOMPurify.sanitize(md.render(content), { FORBID_TAGS: ['style', 'iframe'], FORBID_ATTR: ['style'] })
}
export async function renderMermaidBlocks(root: ParentNode) {
  const blocks = root.querySelectorAll('.mermaid-diagram')
  if (!blocks.length) return
  const mermaid = (await import('mermaid')).default
  mermaid.initialize({ startOnLoad: false, securityLevel: 'strict', theme: document.documentElement.dataset.theme === 'dark' ? 'dark' : 'default' })
  for (const el of blocks) {
    try {
      const { svg } = await mermaid.render('mmd-' + Math.random().toString(36).slice(2), el.textContent || '')
      el.innerHTML = svg
      el.classList.add('mermaid-rendered')
    } catch { el.classList.add('mermaid-error') }
  }
}
/** 给文章里的可运行示例绑定“运行预览”：沙箱 iframe，禁止同源访问。 */
export function hydrateRunBlocks(root: ParentNode) {
  root.querySelectorAll<HTMLElement>('.run-demo').forEach(el => {
    if (el.dataset.ready === '1') return
    el.dataset.ready = '1'
    const code = fromBase64(el.dataset.code || '')
    const stage = el.querySelector<HTMLElement>('.run-demo-stage')
    const button = el.querySelector<HTMLButtonElement>('.run-demo-run')
    if (!stage || !button) return
    button.addEventListener('click', () => {
      const frame = document.createElement('iframe')
      frame.setAttribute('sandbox', 'allow-scripts')
      frame.setAttribute('title', '可运行示例预览')
      frame.srcdoc = code
      stage.replaceChildren(frame)
      el.classList.add('run-on')
      button.textContent = '↻ 重新运行'
    })
  })
}
