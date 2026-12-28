import { defineStore } from 'pinia'
import { ref } from 'vue'
export const useChat = defineStore('chat', () => {
  const open = ref(false)
  const article = ref('')
  const articleTitle = ref('')
  const prompt = ref('')
  function launch(slug = '', title = '') {
    article.value = slug
    articleTitle.value = title
    prompt.value = ''
    open.value = true
  }
  /** 带问题直接打开助手（划词解释 / 翻译）。 */
  function ask(slug = '', title = '', text = '') {
    article.value = slug
    articleTitle.value = title
    prompt.value = text
    open.value = true
  }
  function clearArticle() { article.value = ''; articleTitle.value = '' }
  return { open, article, articleTitle, prompt, launch, ask, clearArticle }
})
