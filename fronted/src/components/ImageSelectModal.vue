<script setup>
/**
 * 图片选择弹框（受控组件）
 *
 * Props：modelValue 控制显隐；images 为「我的图片」列表；mode 支持 single（单选，确认返回 url）/ multi（多选）。
 * single：点击网格项即选中并高亮，确认时 emit('confirm', url) 并关闭；
 * multi：勾选/取消勾选，确认时 emit('confirm', urls) 并关闭。
 * 关闭（× / 取消 / 遮罩）不修改父组件状态。
 */
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'

const props = defineProps({
  modelValue: { type: Boolean, required: true },
  images: { type: Array, default: () => [] },
  mode: { type: String, default: 'single' },
  /** 单选模式下当前已选中的 url（用于回显高亮） */
  selected: { type: String, default: '' },
})
const emit = defineEmits(['update:modelValue', 'confirm'])

const isOpen = ref(props.modelValue)
const selectedUrl = ref('')           // single 模式：当前选中项
const checkedSet = ref(new Set())     // multi 模式：选中 url 集合

/** url 去掉查询参数后作为去重 key */
const keyOf = (url = '') => url.split('?')[0]

// 打开弹框时初始化选中状态；父组件 modelValue 变化时同步
watch(
  () => props.modelValue,
  (v) => {
    isOpen.value = v
    if (v) {
      if (props.mode === 'single') selectedUrl.value = props.selected || ''
      else checkedSet.value = new Set()
    }
  }
)
watch(isOpen, (v) => emit('update:modelValue', v))

/** single：点击即选中 */
const selectImage = (img) => {
  selectedUrl.value = getImageUrl(img)
}

/** multi：勾选/取消勾选 */
const toggleChecked = (img) => {
  const url = getImageUrl(img)
  const key = keyOf(url)
  const next = new Set(checkedSet.value)
  if (next.has(key)) next.delete(key)
  else next.add(key)
  checkedSet.value = next
}

const getImageUrl = (img) => img?.ossUrl || img?.url || ''

const closeModal = () => {
  isOpen.value = false
}

/** single：未选提示；已选回传 url 并关闭。multi：未选提示；回传选中 url 数组并关闭 */
const confirmSelection = () => {
  if (props.mode === 'single') {
    if (!selectedUrl.value) {
      ElMessage.warning('请先选择一张图片')
      return
    }
    emit('confirm', selectedUrl.value)
    isOpen.value = false
    return
  }
  if (!checkedSet.value.size) {
    ElMessage.warning('请先选择图片')
    return
  }
  emit('confirm', [...checkedSet.value])
  isOpen.value = false
}
</script>

<template>
  <el-dialog
    v-model="isOpen"
    width="720px"
    align-center
    append-to-body
    class="image-select-modal"
    :show-close="false"
    :close-on-click-modal="true"
  >
    <template #header>
      <div class="ism-header">
        <h3 class="ism-title">选择图片</h3>
        <button type="button" class="ism-close" aria-label="关闭" @click="closeModal">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" class="ism-close-icon">
            <path d="M6 6l12 12M18 6 6 18" />
          </svg>
        </button>
      </div>
    </template>

    <div class="ism-body">
      <div class="ism-grid">
        <div
          v-for="img in images"
          :key="img.id"
          class="ism-item"
          :class="{ 'ism-item--selected': mode === 'single' ? selectedUrl === getImageUrl(img) : checkedSet.has(keyOf(getImageUrl(img))) }"
          @click="mode === 'single' ? selectImage(img) : toggleChecked(img)"
        >
          <el-image
            :src="getImageUrl(img)"
            fit="cover"
            class="ism-img"
            :preview-src-list="[]"
            :lazy="true"
          />
          <div v-if="mode === 'single'" class="ism-check ism-check--single">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round" class="ism-check-icon">
              <path d="M20 6 9 17l-5-5" />
            </svg>
          </div>
          <div v-else class="ism-check ism-check--multi">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round" class="ism-check-icon">
              <path d="M20 6 9 17l-5-5" />
            </svg>
          </div>
        </div>
      </div>
      <div v-if="!images.length" class="ism-empty">
        <p class="ism-empty-text">暂无图片，请先上传</p>
      </div>
    </div>

    <template #footer>
      <div class="ism-footer">
        <button type="button" class="ism-cancel" @click="closeModal">取消</button>
        <button type="button" class="ism-confirm" @click="confirmSelection">确定</button>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.ism-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.ism-title {
  margin: 0;
  font-size: 15px;
  font-weight: 650;
  color: var(--text);
  letter-spacing: 0.01em;
}
.ism-close {
  width: 28px;
  height: 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  border: none;
  background: transparent;
  border-radius: 6px;
  color: var(--muted);
  cursor: pointer;
  transition: background 0.16s ease, color 0.16s ease;
}
.ism-close:hover {
  background: #F5F3EF;
  color: var(--text);
}
.ism-close-icon {
  width: 16px;
  height: 16px;
  display: block;
}
.ism-body {
  min-height: 320px;
  max-height: 480px;
  overflow-y: auto;
}
.ism-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, 140px);
  gap: 14px;
  justify-content: start;
}
.ism-item {
  position: relative;
  width: 140px;
  height: 186px;
  border-radius: 8px;
  overflow: hidden;
  border: 1px solid var(--border);
  background: #F7F6F3;
  cursor: pointer;
  transition: border-color 0.18s ease, box-shadow 0.18s ease;
}
.ism-item:hover {
  box-shadow: var(--shadow);
  border-color: var(--border-strong);
}
.ism-item--selected {
  border-color: var(--ink);
  box-shadow: 0 0 0 1px var(--ink) inset;
}
.ism-img {
  width: 100%;
  height: 100%;
  display: block;
}
.ism-img :deep(.el-image__inner) {
  width: 100% !important;
  height: 100% !important;
  object-fit: cover;
}
/* 右上角选中标记 */
.ism-check {
  position: absolute;
  top: 8px;
  right: 8px;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  background: var(--ink);
  border: 1px solid rgba(255, 255, 255, 0.8);
  opacity: 0;
  transform: scale(0.8);
  transition: opacity 0.18s ease, transform 0.18s ease;
}
.ism-check--multi {
  background: transparent;
  border: 1.5px solid rgba(255, 255, 255, 0.9);
}
.ism-item--selected .ism-check {
  opacity: 1;
  transform: scale(1);
}
.ism-item--selected .ism-check--multi {
  background: var(--ink);
  border-color: var(--ink);
}
.ism-check-icon {
  width: 11px;
  height: 11px;
}
.ism-empty {
  padding: 80px 0;
  display: flex;
  align-items: center;
  justify-content: center;
}
.ism-empty-text {
  margin: 0;
  color: var(--muted);
  font-size: 13.5px;
}
.ism-footer {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}
.ism-cancel {
  height: 36px;
  padding: 0 18px;
  background: transparent;
  color: var(--text);
  border: 1px solid var(--border-strong);
  border-radius: 6px;
  font-size: 13.5px;
  font-weight: 550;
  cursor: pointer;
  transition: border-color 0.16s ease;
}
.ism-cancel:hover {
  border-color: var(--ink);
}
.ism-confirm {
  height: 36px;
  padding: 0 20px;
  background: var(--ink);
  color: #fff;
  border: none;
  border-radius: 6px;
  font-size: 13.5px;
  font-weight: 600;
  letter-spacing: 0.04em;
  cursor: pointer;
  transition: background 0.16s ease;
}
.ism-confirm:hover {
  background: var(--ink-hover);
}
</style>

<style>
/* el-dialog 容器级样式（append-to-body 渲染在 body 下，需非 scoped） */
.image-select-modal.el-dialog {
  border-radius: 14px;
  border: 1px solid #E7E4DD;
  box-shadow: 0 18px 48px rgba(20, 20, 19, 0.12);
}
.image-select-modal .el-dialog__header {
  padding: 18px 20px 12px;
  margin: 0;
}
.image-select-modal .el-dialog__body {
  padding: 6px 20px 8px;
}
.image-select-modal .el-dialog__footer {
  padding: 12px 20px 18px;
}
</style>
