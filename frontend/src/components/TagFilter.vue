<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, useId, watch } from 'vue'
import { Tag, ChevronDown, Search, Check, X } from '@lucide/vue'

const props=defineProps<{tags:string[];modelValue:string}>()
const emit=defineEmits<{change:[value:string]}>()
const root=ref<HTMLElement>(),trigger=ref<HTMLButtonElement>(),search=ref<HTMLInputElement>()
const opened=ref(false),query=ref(''),active=ref(0),above=ref(false),listMax=ref(245),id=useId()
const options=computed(()=>[{value:'',label:'全部标签'},...props.tags.map(value=>({value,label:value}))]
  .filter(option=>!query.value.trim()||option.label.toLocaleLowerCase().includes(query.value.trim().toLocaleLowerCase())))
const activeId=computed(()=>options.value.length?`${id}-option-${active.value}`:undefined)
async function open(){const rect=root.value?.getBoundingClientRect();if(rect){const below=innerHeight-rect.bottom-16,upper=rect.top-100;above.value=below<360&&upper>below;listMax.value=Math.min(245,Math.max(80,(above.value?upper:below)-140))}opened.value=true;query.value='';active.value=Math.max(0,options.value.findIndex(o=>o.value===props.modelValue));await nextTick();search.value?.focus();scrollActive()}
function close(restore=false){opened.value=false;if(restore)void nextTick(()=>trigger.value?.focus())}
function choose(value:string){emit('change',value);close(true)}
function scrollActive(){void nextTick(()=>document.getElementById(`${id}-option-${active.value}`)?.scrollIntoView({block:'nearest'}))}
function keys(event:KeyboardEvent){
  if(event.key==='Escape'){event.preventDefault();event.stopPropagation();close(true)}
  else if(['ArrowDown','ArrowUp','Home','End'].includes(event.key)){
    event.preventDefault();const n=options.value.length;if(!n)return
    active.value=event.key==='Home'?0:event.key==='End'?n-1:(active.value+(event.key==='ArrowDown'?1:-1)+n)%n;scrollActive()
  }else if(event.key==='Enter'){event.preventDefault();const option=options.value[active.value];if(option)choose(option.value)}
}
function outside(event:PointerEvent){if(opened.value&&!root.value?.contains(event.target as Node))close()}
function focusOut(event:FocusEvent){if(event.relatedTarget&&!root.value?.contains(event.relatedTarget as Node))close()}
watch(query,()=>{active.value=0;scrollActive()})
watch(()=>props.modelValue,()=>close())
onMounted(()=>document.addEventListener('pointerdown',outside))
onUnmounted(()=>document.removeEventListener('pointerdown',outside))
</script>

<template>
  <div ref="root" class="tag-filter" @focusout="focusOut">
    <button ref="trigger" class="tag-trigger" :class="{selected:modelValue,opened}" type="button" aria-label="按标签筛选" aria-haspopup="dialog" :aria-expanded="opened" :aria-controls="`${id}-panel`" @click="opened?close():open()" @keydown.down.prevent="open()" @keydown.esc="close(true)">
      <Tag :size="15"/><span>{{ modelValue||'全部标签' }}</span><ChevronDown :size="15" class="tag-chevron"/>
    </button>
    <Transition name="tag-pop">
      <section v-if="opened" :id="`${id}-panel`" class="tag-popover" :class="{above}" :style="{'--tag-list-max':`${listMax}px`}" role="dialog" aria-label="选择文章标签" @keydown.esc.stop.prevent="close(true)">
        <div class="tag-search"><Search :size="16"/><input ref="search" v-model="query" placeholder="搜索标签" aria-label="搜索标签" role="combobox" aria-autocomplete="list" :aria-expanded="true" :aria-controls="`${id}-list`" :aria-activedescendant="activeId" @keydown="keys"/><button v-if="query" type="button" aria-label="清除标签搜索" @click="query='';search?.focus()"><X :size="14"/></button></div>
        <div class="tag-caption"><span>技术标签</span><span>{{ tags.length }} 个</span></div>
        <div :id="`${id}-list`" class="tag-options" role="listbox" aria-label="文章标签">
          <button v-for="(option,index) in options" :id="`${id}-option-${index}`" :key="option.value" type="button" role="option" tabindex="-1" :aria-selected="modelValue===option.value" :class="{active:index===active,chosen:modelValue===option.value}" @pointermove="active=index" @click="choose(option.value)"><span>{{ option.label }}</span><Check v-if="modelValue===option.value" :size="15"/></button>
        </div>
        <p v-if="!options.length" class="tag-empty">没有匹配的标签</p>
        <div v-if="modelValue" class="tag-footer"><button type="button" @click="choose('')">清除标签筛选 <X :size="13"/></button></div>
      </section>
    </Transition>
  </div>
</template>

<style scoped>
.tag-filter{position:relative;flex-shrink:0;min-width:150px}
.tag-trigger{display:flex;align-items:center;gap:9px;width:100%;height:40px;padding:0 13px;border:1px solid var(--line);border-radius:10px;background:var(--surface);color:var(--muted);font-size:12px;text-align:left;transition:border-color .2s,background .2s}
.tag-trigger>span{max-width:155px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.tag-chevron{margin-left:auto;transition:transform .2s}.opened .tag-chevron{transform:rotate(180deg)}
.tag-trigger:hover,.tag-trigger.opened{border-color:var(--green)}.tag-trigger.selected{color:var(--green);background:var(--subtle)}
.tag-popover{position:absolute;right:0;top:calc(100% + 9px);z-index:20;width:280px;max-width:calc(100vw - 40px);padding:12px;background:var(--surface);border:1px solid var(--line);border-radius:15px;box-shadow:0 15px 45px #2633171a}
.tag-search{display:flex;align-items:center;gap:8px;padding:0 10px;height:38px;background:var(--subtle);border:1px solid var(--line);border-radius:9px;color:var(--muted)}
.tag-search:focus-within{border-color:var(--green)}.tag-search input{width:100%;min-width:0;border:0;background:transparent;color:var(--text);font-size:12px;outline:none}.tag-search button{display:flex;padding:3px;border:0;background:transparent;color:var(--muted)}
.tag-caption{display:flex;justify-content:space-between;padding:13px 6px 7px;font-size:10px;color:var(--muted)}
.tag-options{max-height:var(--tag-list-max,245px);overflow-y:auto;overscroll-behavior:contain;scrollbar-width:thin;scrollbar-color:var(--line) transparent}
.tag-popover.above{top:auto;bottom:calc(100% + 9px)}
.tag-options button{display:flex;align-items:center;justify-content:space-between;gap:12px;width:100%;min-height:35px;padding:8px 10px;border:0;border-radius:7px;background:transparent;color:var(--text);text-align:left;font-size:12px;overflow-wrap:anywhere}
.tag-options button.active{background:var(--subtle)}.tag-options button.chosen{color:var(--green);font-weight:600}
.tag-empty{margin:15px 0;text-align:center;font-size:12px;color:var(--muted)}.tag-footer{border-top:1px solid var(--line);margin-top:8px;padding-top:9px}.tag-footer button{display:flex;align-items:center;justify-content:space-between;width:100%;border:0;background:transparent;color:var(--muted);font-size:11px;padding:5px 6px}.tag-footer button:hover{color:var(--green)}
.tag-pop-enter-active,.tag-pop-leave-active{transition:opacity .15s,transform .15s}.tag-pop-enter-from,.tag-pop-leave-to{opacity:0;transform:translateY(-5px)}
@media(max-width:800px){.tag-filter{width:100%}.tag-popover{left:0;right:0;width:100%;max-width:none}.tag-trigger>span{max-width:none}}
@media(prefers-reduced-motion:reduce){.tag-pop-enter-active,.tag-pop-leave-active,.tag-chevron{transition:none}}
</style>
