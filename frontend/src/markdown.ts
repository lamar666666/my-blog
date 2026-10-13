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
const md=new MarkdownIt({html:false,linkify:true,typographer:true,highlight(code,lang){if(lang&&hljs.getLanguage(lang))return '<pre class="hljs"><code>'+hljs.highlight(code,{language:lang}).value+'</code></pre>';return ''}})
const fence=md.renderer.rules.fence!.bind(md.renderer.rules)
md.renderer.rules.fence=(tokens,idx,opts,env,self)=>{const t=tokens[idx];if(t.info.trim()==='mermaid')return '<div class="mermaid-diagram">'+md.utils.escapeHtml(t.content)+'</div>';return fence(tokens,idx,opts,env,self)}
export function renderMarkdown(content:string){return DOMPurify.sanitize(md.render(content),{FORBID_TAGS:['style','iframe'],FORBID_ATTR:['style']})}
export async function renderMermaidBlocks(root:ParentNode){const blocks=root.querySelectorAll('.mermaid-diagram');if(!blocks.length)return;const mermaid=(await import('mermaid')).default;mermaid.initialize({startOnLoad:false,securityLevel:'strict',theme:document.documentElement.dataset.theme==='dark'?'dark':'default'});for(const el of blocks){try{const{svg}=await mermaid.render('mmd-'+Math.random().toString(36).slice(2),el.textContent||'');el.innerHTML=svg;el.classList.add('mermaid-rendered')}catch{el.classList.add('mermaid-error')}}}
