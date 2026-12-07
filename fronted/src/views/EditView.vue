<script setup>
/**
 * 单张图片编辑页
 *
 * 布局：上方标题 + 占位图/加载态/结果图，底部表单（选择图片、编辑指令、提交/重置）。
 * 要点：打开选择弹框前先 fetch 我的图片列表；提交前校验已选图与指令；成功后展示结果图并可重置。
 */
import { ref } from 'vue'
import { editImage, myImages } from '../services/api'
import ImageSelectModal from '../components/ImageSelectModal.vue'
import editDefaultImg from '../assets/image/edit-default.png'
import loadingGrey from '../assets/image/loading-grey.gif'

// ---------- 状态 ----------
/** 我的图片列表（从接口拉取，打开弹框时用） */
const myImagesList = ref([])
/** 当前选中的图片 URL，提交时传给编辑接口 */
const selectedUrl = ref('')
/** 选择图片弹框是否打开 */
const imageModalOpen = ref(false)
/** 用户输入的编辑指令 */
const editInstruction = ref('')
/** 是否正在请求编辑接口（提交中） */
const isEditLoading = ref(false)
/** 校验或接口报错时的提示文案 */
const editMessage = ref('')
/** 编辑成功后的结果（含 saved_oss_url 等），有值则展示结果图 */
const editResult = ref(null)

/** 从后台拉取「我的图片」列表，供弹框内选择 */
const fetchMyImagesList = async () => {
  try {
    const { data } = await myImages()
    myImagesList.value = data.data || []
  } catch (err) {
    editMessage.value = err?.message || '加载图片失败'
  }
}

/** 打开选择图片弹框前先拉取最新列表，再打开弹框 */
const openImageModal = async () => {
  await fetchMyImagesList()
  imageModalOpen.value = true
}

/** 提交编辑：校验已选图与指令后调用 editImage，成功则写入 editResult */
const submitEdit = async () => {
  if (!selectedUrl.value) {
    editMessage.value = '请先从“我的图片”选择一张图片'
    return
  }
  if (!editInstruction.value?.trim()) {
    editMessage.value = '请输入编辑指令'
    return
  }
  try {
    isEditLoading.value = true
    editMessage.value = ''
    const { data } = await editImage({
      image: selectedUrl.value,
      instruction: editInstruction.value,
    })
    editResult.value = data.data
    editMessage.value = data.message
  } catch (err) {
    editMessage.value = err?.message || '请求失败'
  } finally {
    isEditLoading.value = false
  }
}

/** 重置：清空编辑结果、提示文案、已选图片与输入框，可再次提交 */
const resetEditForm = () => {
  editResult.value = null
  editMessage.value = ''
  selectedUrl.value = ''
  editInstruction.value = ''
}
</script>

<template>
  <div class="card ui-card">
    <!-- 顶部展示区：加载中 | 默认占位图 | 编辑结果图 -->
    <div v-if="isEditLoading" class="edit-hero">
      <h2 class="page-title-result">处理结果</h2>
      <div class="loading-wrap">
        <img :src="loadingGrey" alt="" class="loading-img" />
        <p class="loading-message">AI 计算中…</p>
      </div>
    </div>
    <div v-else-if="editResult" class="result-preview">
      <h2 class="page-title-result">处理结果</h2>
      <el-image
        :src="editResult.saved_oss_url || editResult.url"
        fit="cover"
        class="edit-result-img"
        :preview-src-list="[editResult.saved_oss_url || editResult.url]"
        preview-teleported
      />
    </div>
    <div v-else class="edit-hero">
      <h2 class="page-title">单张图片编辑</h2>
      <img :src="editDefaultImg" alt="" class="edit-default-img" />
    </div>

    <!-- 底部表单：选择图片槽 + 编辑指令输入框 + 提交/重置 -->
    <div class="edit-form-box">
      <div class="edit-form-top">
        <!-- 图片槽：未选显示「选择图片」按钮，已选显示缩略图与删除按钮 -->
        <div class="edit-image-slot">
          <template v-if="!selectedUrl">
            <button type="button" class="edit-select-btn" @click="openImageModal">
              <span class="edit-select-icon">+</span>
              <span class="edit-select-label">图片</span>
            </button>
          </template>
          <template v-else>
            <div class="edit-selected-wrap">
              <div class="edit-selected-img-wrap">
                <el-image
                  :src="selectedUrl"
                  fit="cover"
                  class="edit-selected-img"
                  :preview-src-list="[selectedUrl]"
                  preview-teleported
                />
              </div>
              <button
                v-if="!isEditLoading && !editResult"
                type="button"
                class="edit-delete-btn"
                aria-label="删除图片"
                @click.stop="selectedUrl = ''"
              >
                <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" class="edit-delete-icon">
                  <path d="M6 6l12 12M18 6 6 18" />
                </svg>
              </button>
            </div>
          </template>
        </div>
        <!-- 编辑指令输入框 -->
        <textarea
          class="edit-textarea"
          v-model="editInstruction"
          rows="3"
          placeholder="描述您想呈现的画面，例如：把人物的上衣换成粉色的"
          :disabled="isEditLoading || !!editResult"
        ></textarea>
      </div>
      <!-- 有结果时显示「重置」，否则显示「提交」（需已选图且已输入指令才可点，请求中显示「提交中…」） -->
      <div class="edit-form-actions">
        <template v-if="editResult">
          <button type="button" class="edit-submit-btn" @click="resetEditForm">重置</button>
        </template>
        <template v-else>
          <button type="button" class="edit-submit-btn" :disabled="isEditLoading || !selectedUrl || !editInstruction.trim()" @click="submitEdit">
            {{ isEditLoading ? '提交中…' : '提交' }}
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" class="edit-submit-icon">
              <path d="M5 12h14" />
              <path d="m13 6 6 6-6 6" />
            </svg>
          </button>
        </template>
      </div>
    </div>

    <!-- 选择图片弹框：单选，确认后把选中的 url 赋给 selectedUrl -->
    <ImageSelectModal
      v-model="imageModalOpen"
      :images="myImagesList"
      :selected="selectedUrl"
      mode="single"
      @confirm="(url) => (selectedUrl = url)"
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
.edit-result-img {
  width: 300px;
  height: 400px;
  border-radius: 8px;
}
.edit-hero {
  margin-top: 18px;
}
.result-preview {
  margin-top: 18px;
}
.edit-default-img {
  width: 483px;
  max-width: 100%;
  height: 323px;
  display: block;
  object-fit: contain;
  border-radius: 10px;
}
/* 提交后展示的「AI计算中」加载态（与 MergeView 一致） */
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

/* ---------- 底部表单框 ---------- */
.edit-form-box {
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
.edit-form-top {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

/* 选择图片槽：80x80 占位按钮 / 已选缩略图 + 删除按钮 */
.edit-image-slot {
  width: 80px;
  height: 80px;
  flex-shrink: 0;
}
.edit-selected-wrap {
  position: relative;
  width: 80px;
  height: 80px;
  overflow: visible;
  cursor: pointer;
}
.edit-selected-img-wrap {
  width: 100%;
  height: 100%;
  border-radius: 6px;
  overflow: hidden;
  background: #F7F6F3;
  border: 1px solid var(--border);
}
.edit-selected-img {
  width: 100%;
  height: 100%;
  display: block;
}
.edit-selected-img :deep(.el-image__inner) {
  width: 100% !important;
  height: 100% !important;
  object-fit: cover;
}
.edit-delete-btn {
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
.edit-delete-btn:hover {
  background: var(--ink-hover);
}
.edit-delete-icon {
  width: 9px;
  height: 9px;
}
.edit-select-btn {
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
.edit-select-btn:hover {
  border-color: var(--ink);
  background: #F3F1ED;
}
.edit-select-icon {
  font-size: 22px;
  font-weight: 300;
  color: var(--muted);
  line-height: 1;
}
.edit-select-label {
  font-size: 12.5px;
  color: var(--muted);
}
.edit-textarea {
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
.edit-textarea::placeholder {
  color: rgba(20, 20, 19, 0.32);
}
.edit-textarea:focus {
  box-shadow: none;
}
.edit-form-actions {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
.edit-submit-btn {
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
.edit-submit-btn:hover:not(:disabled) {
  background: var(--ink-hover);
}
.edit-submit-btn:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}
.edit-submit-icon {
  width: 14px;
  height: 14px;
  display: block;
}
</style>
