import { defineStore } from 'pinia'
import { ref } from 'vue'
export const useChat = defineStore('chat', () => {
  const open = ref(false)
  const article = ref('')
  const articleTitle = ref('')
  function launch(slug = '', title = '') {
    article.value = slug
    articleTitle.value = title
    open.value = true
  }
  function clearArticle() { article.value = ''; articleTitle.value = '' }
  return { open, article, articleTitle, launch, clearArticle }
})
