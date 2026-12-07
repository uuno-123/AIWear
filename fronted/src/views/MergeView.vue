<script setup>
/**
 * 合并两张图片页
 *
 * 布局与编辑页类似：顶部默认图/加载/结果图，底部为两个独立图片槽 + 指令 + 提交/重置。
 * 要点：两个图片槽互不影响，通过 imageModalSlot 区分当前为哪个槽选图；提交时校验两张图已选且不相同。
 */
import { ref, computed } from 'vue'
import { ElMessage } from 'element-plus'
import { mergeImages, myImages } from '../services/api'
import ImageSelectModal from '../components/ImageSelectModal.vue'
import mergeDefaultImg from '../assets/image/merge-default.png'
import loadingGrey from '../assets/image/loading-grey.gif'

// ---------- 状态 ----------
const myImagesList = ref([])
const selectedUrl1 = ref('')
const selectedUrl2 = ref('')
const imageModalOpen = ref(false)
/** 当前打开弹框是为哪个槽选图：1 或 2 */
const imageModalSlot = ref(1)
/** 合并指令（用户输入的描述） */
const mergeInstruction = ref('')
/** 合并接口是否请求中 */
const isMergeLoading = ref(false)
/** 合并接口返回的结果（后端可能返回 saveUrl / saved_oss_url / url） */
const mergeResult = ref(null)

/** 用于展示的合并结果图地址（优先持久化到业务 OSS 的 saveUrl） */
const mergeResultImageUrl = computed(() => {
  const r = mergeResult.value
  if (!r) return ''
  return r.saveUrl || r.saved_oss_url || r.url || ''
})

/** 从后台获取「我的图片」列表 */
const fetchMyImagesList = async () => {
  try {
    const { data } = await myImages()
    myImagesList.value = data.data || []
  } catch (err) {
    ElMessage.error(err?.message || '加载图片失败')
  }
}

/** 为指定槽打开选择图片弹框（每次只选一张，仅影响该槽） */
const openImageModal = async (slot) => {
  imageModalSlot.value = slot
  await fetchMyImagesList()
  imageModalOpen.value = true
}

/** 弹框确认时，把选中的 url 写入当前槽 */
const onModalConfirm = (url) => {
  if (imageModalSlot.value === 1) selectedUrl1.value = url || ''
  else selectedUrl2.value = url || ''
}

/** 当前弹框对应的已选 url（用于传给 ImageSelectModal selected） */
const modalSelectedUrl = () =>
  imageModalSlot.value === 1 ? selectedUrl1.value : selectedUrl2.value

/** 提交合并请求 */
const submitMerge = async () => {
  if (!selectedUrl1.value || !selectedUrl2.value) {
    ElMessage.warning('请从“我的图片”选齐两张图片')
    return
  }
  if (selectedUrl1.value === selectedUrl2.value) {
    ElMessage.warning('两张图片不能相同')
    return
  }
  if (!mergeInstruction.value?.trim()) {
    ElMessage.warning('请输入合并指令')
    return
  }
  try {
    isMergeLoading.value = true
    const { data } = await mergeImages({
      image1: selectedUrl1.value,
      image2: selectedUrl2.value,
      instruction: mergeInstruction.value,
    })
    mergeResult.value = data.data
  } catch (err) {
    ElMessage.error(err?.message || '请求失败')
  } finally {
    isMergeLoading.value = false
  }
}

/** 重置：清空合并结果、两张已选图与指令输入框 */
const resetMergeForm = () => {
  mergeResult.value = null
  selectedUrl1.value = ''
  selectedUrl2.value = ''
  mergeInstruction.value = ''
}
</script>

<template>
  <div class="card ui-card">
    <!-- 顶部展示区：加载中 | 默认占位图 | 合并结果图 -->
    <div v-if="isMergeLoading" class="merge-hero">
      <h2 class="page-title-result">处理结果</h2>
      <div class="loading-wrap">
        <img :src="loadingGrey" alt="" class="loading-img" />
        <p class="loading-message">AI 计算中…</p>
      </div>
    </div>
    <div v-else-if="mergeResult"  class="result-preview">
      <h2 class="page-title-result">处理结果</h2>
      <el-image
        :src="mergeResultImageUrl"
        fit="cover"
        class="merge-result-img"
        :preview-src-list="mergeResultImageUrl ? [mergeResultImageUrl] : []"
        preview-teleported
      />
    </div>
    <div v-else class="merge-hero">
      <h2 class="page-title">合并 2 张图片</h2>
      <img :src="mergeDefaultImg" alt="" class="merge-default-img" />
    </div>

    <!-- 底部表单：图片1槽 + 图片2槽 + 指令输入 + 提交/重置 -->
    <div class="merge-form-box">
      <div class="merge-form-top">
        <!-- 两个独立的图片槽，互不影响：每次只选一张，各自可单独删除 -->
        <div class="merge-slots">
          <div class="merge-image-slot">
            <template v-if="!selectedUrl1">
              <button type="button" class="merge-select-btn" @click="openImageModal(1)">
                <span class="merge-select-icon">+</span>
                <span class="merge-select-label">图片 1</span>
              </button>
            </template>
            <template v-else>
              <div class="merge-selected-wrap">
                <div class="merge-selected-img-wrap">
                  <el-image
                    :src="selectedUrl1"
                    fit="cover"
                    class="merge-selected-img"
                    :preview-src-list="[selectedUrl1]"
                    preview-teleported
                  />
                </div>
                <span class="merge-slot-num">1</span>
                <button
                  v-if="!isMergeLoading && !mergeResult"
                  type="button"
                  class="merge-delete-btn"
                  aria-label="删除图片1"
                  @click.stop="selectedUrl1 = ''"
                >
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" class="merge-delete-icon">
                    <path d="M6 6l12 12M18 6 6 18" />
                  </svg>
                </button>
              </div>
            </template>
          </div>
          <div class="merge-image-slot">
            <template v-if="!selectedUrl2">
              <button type="button" class="merge-select-btn" @click="openImageModal(2)">
                <span class="merge-select-icon">+</span>
                <span class="merge-select-label">图片 2</span>
              </button>
            </template>
            <template v-else>
              <div class="merge-selected-wrap">
                <div class="merge-selected-img-wrap">
                  <el-image
                    :src="selectedUrl2"
                    fit="cover"
                    class="merge-selected-img"
                    :preview-src-list="[selectedUrl2]"
                    preview-teleported
                  />
                </div>
                <span class="merge-slot-num">2</span>
                <button
                  v-if="!isMergeLoading && !mergeResult"
                  type="button"
                  class="merge-delete-btn"
                  aria-label="删除图片2"
                  @click.stop="selectedUrl2 = ''"
                >
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" class="merge-delete-icon">
                    <path d="M6 6l12 12M18 6 6 18" />
                  </svg>
                </button>
              </div>
            </template>
          </div>
        </div>
        <!-- 合并指令输入框，请求中或已有结果时禁用 -->
        <textarea
          :disabled="isMergeLoading || !!mergeResult"
          class="merge-textarea"
          v-model="mergeInstruction"
          rows="3"
          placeholder="描述您想呈现的画面，例如：给图2的人物换上图1的衣服"
        ></textarea>
      </div>
      <!-- 有结果时显示「重置」，否则显示「提交」（需两张图且已输入指令才可点） -->
      <div class="merge-form-actions">
        <template v-if="mergeResult">
          <button type="button" class="merge-submit-btn" @click="resetMergeForm">重置</button>
        </template>
        <template v-else>
          <button
            type="button"
            class="merge-submit-btn"
            :disabled="isMergeLoading || !selectedUrl1 || !selectedUrl2 || !mergeInstruction.trim()"
            @click="submitMerge"
          >
            {{ isMergeLoading ? '提交中…' : '提交' }}
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" class="merge-submit-icon">
              <path d="M5 12h14" />
              <path d="m13 6 6 6-6 6" />
            </svg>
          </button>
        </template>
      </div>
    </div>

    <!-- 选择图片弹框：单选，仅作用于当前槽（imageModalSlot） -->
    <ImageSelectModal
      v-model="imageModalOpen"
      :images="myImagesList"
      :selected="modalSelectedUrl()"
      mode="single"
      @confirm="onModalConfirm"
    />
  </div>
</template>

<style scoped>
/* ---------- 卡片与标题 ---------- */
.card {
  padding: 24px;
  display: flex;
  flex-direction: column;
  align-items: center;
}
.page-title {
  text-align: center;
  width: 100%;
}
.page-title-result {
  font-weight: 450;
  font-size: 13px;
  color: var(--muted);
  letter-spacing: 0.06em;
  text-align: center;
}

/* ---------- 顶部展示区：默认图 / 加载中 / 结果图 ---------- */
.merge-hero {
  margin-top: 18px;
}
.merge-default-img {
  width: 729px;
  max-width: 100%;
  height: 323px;
  display: block;
  object-fit: contain;
  border-radius: 10px;
}
.loading-wrap {
  width: 300px;
  height: 400px;
  background: #F7F6F3;
  border: 1px solid var(--border);
  border-radius: 8px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
}
.loading-img {
  width: 16px;
  height: 16px;
}
.loading-message {
  font-weight: 450;
  font-size: 13px;
  color: var(--muted);
  animation: loading-pulse 1.2s ease-in-out infinite;
}
@keyframes loading-pulse {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.5; }
}
.result-preview {
  margin-top: 18px;
}
.merge-result-img {
  width: 300px;
  height: 400px;
  border-radius: 8px;
}

/* ---------- 底部表单框 ---------- */
.merge-form-box {
  margin-top: 24px;
  padding: 20px;
  width: 710px;
  max-width: 100%;
  min-height: 207px;
  box-sizing: border-box;
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 10px;
}
.merge-form-top {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

/* 两个图片槽并排，互不影响 */
.merge-slots {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
}
.merge-image-slot {
  width: 80px;
  height: 80px;
  flex-shrink: 0;
}
.merge-selected-wrap {
  position: relative;
  width: 80px;
  height: 80px;
  overflow: visible;
  cursor: pointer;
}
/* 图片左下角序号角标 */
.merge-slot-num {
  position: absolute;
  left: 0;
  bottom: 0;
  z-index: 2;
  min-width: 18px;
  height: 18px;
  padding: 0 6px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--ink);
  color: #fff;
  font-size: 11px;
  font-weight: 600;
  border-radius: 4px;
  pointer-events: none;
}
.merge-selected-img-wrap {
  width: 100%;
  height: 100%;
  border-radius: 6px;
  overflow: hidden;
  background: #F7F6F3;
  border: 1px solid var(--border);
}
.merge-selected-img {
  width: 100%;
  height: 100%;
  display: block;
}
.merge-selected-img :deep(.el-image__inner) {
  width: 100% !important;
  height: 100% !important;
  object-fit: cover;
}
.merge-delete-btn {
  position: absolute;
  top: -8px;
  right: -8px;
  z-index: 2;
  width: 18px;
  height: 18px;
  padding: 0;
  border: none;
  background: var(--ink);
  color: #fff;
  border-radius: 50%;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background 0.16s ease;
}
.merge-delete-btn:hover:not(:disabled) {
  background: var(--ink-hover);
}
.merge-delete-btn:disabled {
  opacity: 0.4;
  cursor: not-allowed;
  pointer-events: none;
}
.merge-delete-icon {
  width: 9px;
  height: 9px;
}
.merge-select-btn {
  flex-shrink: 0;
  width: 80px;
  height: 80px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  background: #F7F6F3;
  border: 1px dashed var(--border-strong);
  border-radius: 6px;
  cursor: pointer;
  transition: border-color 0.16s ease, background 0.16s ease;
  padding: 0;
}
.merge-select-btn:hover {
  border-color: var(--ink);
  background: #F3F1ED;
}
.merge-select-icon {
  font-size: 22px;
  font-weight: 300;
  color: var(--muted);
  line-height: 1;
}
.merge-select-label {
  font-size: 12.5px;
  color: var(--muted);
}

/* 指令输入框 */
.merge-textarea {
  width: 100%;
  min-width: 0;
  padding: 8px 0;
  border: none;
  border-radius: 0;
  outline: none;
  font-size: 14px;
  line-height: 1.6;
  resize: vertical;
  font-family: inherit;
  background: transparent;
  box-sizing: border-box;
  color: var(--text);
}
.merge-textarea::placeholder {
  color: rgba(20, 20, 19, 0.32);
}
.merge-textarea:focus {
  box-shadow: none;
}

/* 提交/重置按钮区 */
.merge-form-actions {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
.merge-submit-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  min-width: 88px;
  height: 38px;
  padding: 0 18px;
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
.merge-submit-btn:hover:not(:disabled) {
  background: var(--ink-hover);
}
.merge-submit-btn:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}
.merge-submit-icon {
  width: 14px;
  height: 14px;
  display: block;
}
</style>
