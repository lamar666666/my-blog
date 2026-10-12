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
export function renderMarkdown(content:string){return DOMPurify.sanitize(md.render(content),{FORBID_TAGS:['style','iframe'],FORBID_ATTR:['style']})}
