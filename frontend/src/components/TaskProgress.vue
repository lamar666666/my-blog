<script setup lang="ts">
import {computed} from 'vue'
import {Check, Circle, LoaderCircle, CircleAlert} from '@lucide/vue'
import type {TaskGoal} from '../assistant/task-progress'
import {goalSummary} from '../assistant/task-progress'
const props=defineProps<{goals:TaskGoal[];active?:boolean}>()
const summary=computed(()=>goalSummary(props.goals))
const labels={PENDING:'待处理',RUNNING:'执行中',COMPLETED:'已确认',FAILED:'失败'}
</script>
<template><details v-if="goals.length" class="task-progress" :open="active||summary.failed>0"><summary>任务进度 <span>{{ summary.completed }} / {{ summary.total }}</span><small v-if="summary.failed">{{ summary.failed }} 项失败</small></summary><ol><li v-for="goal in goals" :key="goal.id" :class="goal.status.toLowerCase()"><Check v-if="goal.status==='COMPLETED'" :size="14"/><LoaderCircle v-else-if="goal.status==='RUNNING'" :size="14" class="spin"/><CircleAlert v-else-if="goal.status==='FAILED'" :size="14"/><Circle v-else :size="12"/><div><span>{{ goal.title }}</span><p v-if="goal.status==='FAILED'&&goal.error">{{ goal.error }}</p></div><small>{{ labels[goal.status] }}</small></li></ol></details></template>
<style scoped>
.task-progress{border:1px solid var(--line);border-radius:10px;margin:10px 0;padding:10px 12px;background:var(--surface);font-size:11px}.task-progress summary{cursor:pointer;color:var(--muted)}.task-progress summary>span{margin-left:8px;color:var(--green)}.task-progress summary>small{margin-left:8px;color:#ac5941}.task-progress ol{list-style:none;padding:0;margin:10px 0 0}.task-progress li{display:flex;gap:8px;align-items:flex-start;padding:7px 0;border-top:1px solid var(--line);color:var(--muted)}.task-progress li>svg{margin-top:3px;flex-shrink:0}.task-progress li>div{flex:1;min-width:0;overflow-wrap:anywhere}.task-progress li>small{flex-shrink:0;font-size:10px}.task-progress p{margin:4px 0 0;font-size:10px;line-height:1.6}.task-progress .completed{color:var(--green)}.task-progress .running{color:var(--text)}.task-progress .failed{color:#ac5941}
</style>
