import base64
import json
import os
import tempfile
import uuid
import threading
import re
import traceback
import hmac
import ipaddress
import socket
from urllib.parse import urlparse

from PIL import Image
import requests
import redis
import torch
from transformers import CLIPModel, CLIPProcessor
from dashscope.aigc import MultiModalConversation
from deepagents import create_deep_agent
from flask import Flask, request, jsonify
from io import BytesIO

from flask.cli import load_dotenv
from langchain_community.chat_models.tongyi import ChatTongyi
from langchain_core.messages.human import HumanMessage
from langchain_core.prompts.chat import ChatPromptTemplate
from langchain_core.tools import tool
from sympy.physics.vector.printing import params

# 创建Flask应用实例
app = Flask(__name__)

# 获取配置信息
load_dotenv()

API_KEY = os.getenv("DASHSCOPE_API_KEY")

# ------------------------------------------------------------
# 安全修复：服务间鉴权
# Python 服务只在 Docker 内部网络被 Java 后端调用，不对公网暴露。
# 配置 PYTHON_INTERNAL_TOKEN 后，所有 /api/ 请求必须携带一致的
# X-Internal-Token；留空表示不启用（兼容宿主独立开发），令牌绝不硬编码。
# ------------------------------------------------------------
INTERNAL_TOKEN = os.getenv("PYTHON_INTERNAL_TOKEN", "")


@app.before_request
def require_internal_token():
    if not INTERNAL_TOKEN:
        return None
    provided = request.headers.get("X-Internal-Token", "")
    if not hmac.compare_digest(provided, INTERNAL_TOKEN):
        return jsonify({"success": False, "error": "unauthorized"}), 401
    return None


# ------------------------------------------------------------
# 安全修复：图片下载 SSRF 防护
# 上传向量化接口接受 http(s) 图片地址，必须拒绝回环 / 私网 / 链路本地 /
# 云元数据地址、危险协议、重定向绕过、超大文件与非图片响应。
# 内部可信路径（AIWEAR_INTERNAL_BASE_URL 对应的 /files/**）走白名单，
# 避免把 Java→Python 的正常跨服务取图一并误杀。
# ------------------------------------------------------------
MAX_IMAGE_BYTES = 20 * 1024 * 1024
ALLOWED_IMAGE_CONTENT_TYPES = {
    "image/jpeg", "image/png", "image/webp", "image/gif", "image/bmp",
}
INTERNAL_BASE_URL = os.getenv("AIWEAR_INTERNAL_BASE_URL", "").rstrip("/")


def _assert_public_ip(ip_text):
    ip = ipaddress.ip_address(ip_text)
    if (ip.is_private or ip.is_loopback or ip.is_link_local
            or ip.is_reserved or ip.is_multicast or ip.is_unspecified):
        raise ValueError("禁止访问内网 / 回环 / 链路本地 / 云元数据地址")


def _validate_image_url(url):
    parsed = urlparse(url)
    if parsed.scheme not in ("http", "https"):
        raise ValueError("图片地址仅支持 http/https 协议")
    if not parsed.hostname or parsed.username or parsed.password:
        raise ValueError("图片地址格式不合法")
    # 仅放行配置的可信内部基址下的 /files/ 路径
    if INTERNAL_BASE_URL and url.startswith(INTERNAL_BASE_URL + "/files/"):
        return
    try:
        port = parsed.port or (443 if parsed.scheme == "https" else 80)
        resolved = socket.getaddrinfo(parsed.hostname, port, proto=socket.IPPROTO_TCP)
    except (socket.gaierror, ValueError):
        raise ValueError("图片地址域名解析失败")
    for info in resolved:
        _assert_public_ip(info[4][0])


def _download_image(url):
    """校验 URL 后流式下载图片，限制大小、类型并禁止重定向。"""
    _validate_image_url(url)
    with requests.get(url, timeout=(5, 20), allow_redirects=False, stream=True) as resp:
        if resp.status_code in (301, 302, 303, 307, 308):
            raise ValueError("图片地址不允许重定向")
        if resp.status_code != 200:
            raise ValueError("下载图片失败，status=%s" % resp.status_code)
        content_type = resp.headers.get("Content-Type", "").split(";")[0].strip().lower()
        if content_type and content_type not in ALLOWED_IMAGE_CONTENT_TYPES:
            raise ValueError("响应不是允许的图片类型: %s" % content_type)
        declared = resp.headers.get("Content-Length", "")
        if declared.isdigit() and int(declared) > MAX_IMAGE_BYTES:
            raise ValueError("图片超过 20MB 大小限制")
        chunks, total = [], 0
        for chunk in resp.iter_content(64 * 1024):
            if not chunk:
                continue
            total += len(chunk)
            if total > MAX_IMAGE_BYTES:
                raise ValueError("图片超过 20MB 大小限制")
            chunks.append(chunk)
        return b"".join(chunks)

# Redis 配置（优先读 .env，默认 Docker 本地：127.0.0.1:6379 / db 0）
REDIS_HOST = os.getenv("REDIS_HOST", "127.0.0.1")
REDIS_PORT = int(os.getenv("REDIS_PORT", "6379"))
REDIS_DB = int(os.getenv("REDIS_DB", "0"))
REDIS_TIMEOUT_SECS = 2

_redis_client = redis.Redis(
    host=REDIS_HOST,
    port=REDIS_PORT,
    db=REDIS_DB,
    socket_timeout=REDIS_TIMEOUT_SECS,
    socket_connect_timeout=REDIS_TIMEOUT_SECS,
    decode_responses=True,
)

# CLIP 模型目录（优先读 .env，默认取项目内 models 目录）
CLIP_MODEL_DIR = os.getenv(
    "CLIP_MODEL_DIR",
    os.path.join(os.path.dirname(os.path.abspath(__file__)), "models", "clip-vit-base-patch16"),
)
_clip_model = None
_clip_processor = None
_clip_lock = threading.Lock()


def get_clip_model_and_processor():
    """
    延迟加载本地 CLIP 模型，避免每次请求重复加载。
    该模型的 image embedding 维度通常为 512。
    """
    global _clip_model, _clip_processor
    if _clip_model is not None and _clip_processor is not None:
        return _clip_model, _clip_processor

    if not os.path.isdir(CLIP_MODEL_DIR):
        raise RuntimeError(
            f"CLIP 模型目录不存在：{CLIP_MODEL_DIR}，请先把 clip-vit-base-patch16 下载到该目录"
        )

    # 简单单例锁，确保并发下只加载一次
    with _clip_lock:
        if _clip_model is None or _clip_processor is None:
            _clip_processor = CLIPProcessor.from_pretrained(CLIP_MODEL_DIR)
            _clip_model = CLIPModel.from_pretrained(CLIP_MODEL_DIR)
            _clip_model.eval()

    return _clip_model, _clip_processor

# 将图片bytes转换成base_uri
def process_image(image_data : bytes) -> str:
    img = Image.open(BytesIO(image_data))
    image_format = (img.format).lower()
    image_base64 = base64.b64encode(image_data).decode("utf-8")
    data_uri = f"data:{image_format};base64,{image_base64}"
    return data_uri

# 调用大模型生成图片文字描述信息
def describe_image(image_data : bytes) -> str:
    try:
        # 1. 先把图片转化成base64
        data_uri = process_image(image_data)
        # 2. 直接调用 DashScope MultiModalConversation（绕开 ChatTongyi 的错误处理 bug）
        messages = [
            {
                "role": "user",
                "content": [
                    {"image": data_uri},
                    {
                        "text": (
                            "用一句话简要地概括这张图片的内容，"
                            "并给出3到5个关键词（使用逗号分隔开），不要过多地解释"
                        )
                    },
                ],
            }
        ]
        response = MultiModalConversation.call(
            model="qwen3-vl-plus",
            messages=messages,
            api_key=API_KEY,
        )
        if response.status_code == 200:
            return response.output.choices[0].message.content[0]["text"]
        else:
            print(f"生成图片描述失败: code={response.code}, message={response.message}")
            return ""
    except Exception as e:
        print(f"生成图片的文字描述信息出现异常:{e}")
        traceback.print_exc()
        return ""




# 对图片的描述信息做最终的判定
def validate_image(image_desc : str) -> bool:
    try:
        messages = [
            {
                "role": "system",
                "content": [
                    {
                        "text": (
                            "你是一个图片审核助手，当前的业务只允许两种图片："
                            "1) 衣服/服装/穿搭相关;"
                            "2) 人物人像(人脸照、半身照、全身照).\n"
                            "需要你来判断当前图片的内容是否是以上两类图片，如果是输出是，如果否输出否。"
                            "请严格只输出是或者否，不要别的内容"
                        )
                    }
                ],
            },
            {
                "role": "user",
                "content": [{"text": f"图片文字描述: {image_desc}"}],
            },
        ]

        response = MultiModalConversation.call(
            model="qwen3.7-plus",
            messages=messages,
            api_key=API_KEY,
        )
        if response.status_code == 200:
            text = response.output.choices[0].message.content
            # content 可能是字符串或 [{"text": ...}]
            if isinstance(text, list):
                text = text[0].get("text", "")
            return str(text).startswith("是")
        else:
            print(f"图片审核失败: code={response.code}, message={response.message}")
            return False
    except Exception as e:
        print(f"做图片内容判定的时候出现异常:{e}")
        traceback.print_exc()
        return False


def clip_image_to_512d(image_data: bytes) -> list:
    """
    把上传图片转成 CLIP 512 维向量（float 列表）。

    归一化后的向量更适合做余弦相似度检索。
    """
    model, processor = get_clip_model_and_processor()

    img = Image.open(BytesIO(image_data)).convert("RGB")
    inputs = processor(images=img, return_tensors="pt")

    with torch.no_grad():
        # 当前 transformers 版本下，get_image_features 返回 BaseModelOutputWithPooling
        # 其中向量通常在 pooler_output 字段里。
        out = model.get_image_features(**inputs)
        if hasattr(out, "pooler_output") and out.pooler_output is not None:
            image_features = out.pooler_output
        elif hasattr(out, "image_embeds") and out.image_embeds is not None:
            image_features = out.image_embeds
        else:
            image_features = out
        image_features = image_features / image_features.norm(dim=-1, keepdim=True)

    vec = image_features[0].detach().cpu().tolist()
    if len(vec) != 512:
        raise ValueError(f"CLIP embedding 维度期望为 512，实际为 {len(vec)}")

    # 降低 Redis 里 JSON 体积，检索时精度通常足够
    vec = [round(float(x), 6) for x in vec]
    return vec


def cosine_similarity_512(a: list, b: list) -> float:
    """
    计算两个 512 维向量的余弦相似度。
    约定：向量已经做过 L2 归一化时，余弦相似度可近似为点积。
    """
    if a is None or b is None:
        return 0.0
    if len(a) != 512 or len(b) != 512:
        return 0.0
    try:
        s = 0.0
        for i in range(512):
            s += float(a[i]) * float(b[i])
        return float(s)
    except Exception:
        return 0.0


def _normalize_text_for_similarity(s: str) -> str:
    if s is None:
        return ""
    s = str(s).strip().lower()
    if not s:
        return ""
    # 把各种空白压缩成单空格；移除大多数标点符号（保留中英文数字与空白）
    s = re.sub(r"\s+", " ", s)
    s = re.sub(r"[^\w\u4e00-\u9fff\s]", " ", s)
    s = re.sub(r"\s+", " ", s).strip()
    return s


def _char_ngrams(s: str, n: int = 2) -> set:
    if not s:
        return set()
    if len(s) <= n:
        return {s}
    return {s[i : i + n] for i in range(0, len(s) - n + 1)}


def text_similarity(query: str, description: str) -> float:
    """
    文本相似度（不使用向量/模型），返回 [0,1]：
    - 查询词完整出现在描述中 -> 1.0（关键词命中，不受描述长度稀释）
    - 查询词与描述中的某个词互为包含 -> 0.9
    - 否则退化为 2-gram 字符集合的 Jaccard
    """
    q = _normalize_text_for_similarity(query)
    d = _normalize_text_for_similarity(description)
    if not q or not d:
        return 0.0

    # 1) 完整包含：最强的关键词命中信号
    if q in d:
        return 1.0

    # 2) 查询词与描述中的某个词互相包含（如 卫衣 / 卫衣外套）
    for token in d.split():
        if token and (token in q or q in token):
            return 0.9

    # 3) 兜底：字符 2-gram Jaccard
    q2 = _char_ngrams(q, 2)
    d2 = _char_ngrams(d, 2)
    if not q2 or not d2:
        return 0.0
    return float(len(q2 & d2) / max(1, len(q2 | d2)))


def llm_relevance_scores(query: str, descriptions: list) -> list:
    """
    用大模型给 query 与每条描述打语义相关度（0~1）。
    用于关键词全部落空时的兜底，例如 query=上衣 而描述里只出现"卫衣"。
    失败时返回空列表，由调用方降级处理。
    """
    if not descriptions:
        return []
    numbered = "\n".join(f"{i + 1}. {d}" for i, d in enumerate(descriptions))
    prompt = (
        "你是图片检索助手。下面每行是一条图片描述，请判断每条描述与查询词的语义相关度。\n"
        f"查询词：{query}\n"
        f"图片描述：\n{numbered}\n"
        "相关度取 0 到 1 之间的数字：1 表示完全匹配，0 表示无关。"
        "同义词、上位词、下位词都属于相关（例如 上衣 与 卫衣 相关，裤子 与 牛仔裤 相关）。\n"
        f"只输出一个 JSON 数组，长度必须为 {len(descriptions)}，元素为数字，不要输出任何其他内容。"
    )
    try:
        messages = [{"role": "user", "content": [{"text": prompt}]}]
        response = MultiModalConversation.call(
            model="qwen3.7-plus",
            messages=messages,
            api_key=API_KEY,
        )
        if response.status_code != 200:
            print(f"语义打分失败: code={response.code}, message={response.message}")
            return []

        content = response.output.choices[0].message.content
        text = content[0]["text"] if isinstance(content, list) else str(content)
        text = text.strip().replace("`", "")
        start, end = text.find("["), text.rfind("]")
        if start == -1 or end == -1:
            print(f"语义打分结果无法解析: {text[:200]}")
            return []

        scores = [float(x) for x in json.loads(text[start : end + 1])]
        if len(scores) != len(descriptions):
            print(f"语义打分数量不匹配: 期望 {len(descriptions)}，实际 {len(scores)}")
            return []
        return scores
    except Exception as e:
        print(f"语义打分出现异常: {e}")
        traceback.print_exc()
        return []



# 定义审核图片的接口路由
@app.route("/api/validate-image", methods = ["POST"])
def validate_image_api():
    try:
        file = request.files["file"]
        image_data = file.read()
        desc = describe_image(image_data) # 调用大模型生成图片文字描述信息
        allow = validate_image(desc)     # 二次调用大模型，处理文字描述信息判断当前图片是否符合要求
        return jsonify({"code":200, "allow": allow}), 200
    except Exception as e:
        print(f"执行审核图片操作捕获异常:{e}")
        return jsonify({"code":500, "allow": False}), 500


def _get_field_from_request(name: str, default=None):
    """兼容 JSON body 与 form body 的字段读取。"""
    # JSON body（不强依赖 Content-Type，避免前端没设置导致读取失败）
    body = request.get_json(silent=True) or {}
    if name in body:
        return body.get(name, default)

    # form-data / x-www-form-urlencoded
    if name in request.form:
        return request.form.get(name, default)

    # query string
    if name in request.args:
        return request.args.get(name, default)

    return default


def _extract_user_id():
    user_id = _get_field_from_request("userId")
    if user_id is None:
        user_id = _get_field_from_request("user_id")
    if user_id is None:
        raise ValueError("userId 不能为空")

    # 允许前端传字符串数字
    try:
        return int(user_id)
    except Exception:
        return str(user_id)


def _extract_oss_url():
    for key in [
        "ossUrl",
        "oss_url",
        "oss_address",
        "ossAddress",
        "imageOssUrl",
        "image_oss_url",
    ]:
        v = _get_field_from_request(key)
        if v:
            return v

    # 兜底：有些前端把字段叫 url
    v = _get_field_from_request("url")
    return v


@app.route("/api/upload-image", methods=["POST"])
def upload_image_api():
    """
    接收参数:
    - ossUrl / oss_address: 图片 OSS 地址（已可访问的 http(s) URL）
    - userId: 用户 ID

    处理流程:
    1) 下载 OSS 图片 -> bytes
    2) 调用 qwen-vl-max 生成图片描述
    3) 调用本地 CLIP 生成 512 维向量
    4) 把 {userId, description, embedding} 写入 Redis（JSON 格式）
    """
    try:
        user_id = _extract_user_id()
        oss_url = _extract_oss_url()
        if not oss_url:
            return jsonify({"success": False, "error": "ossUrl/oss_address 不能为空"}), 400

        # 下载图片：先做 SSRF / 协议 / 类型 / 大小校验，再流式读取
        image_data = _download_image(oss_url)
        if not image_data:
            return jsonify({"success": False, "error": "下载到的图片为空"}), 400

        # 1) qwen-vl-max: 描述
        description = describe_image(image_data)
        if not description:
            return jsonify({"success": False, "error": "生成图片描述失败"}), 500

        # 2) CLIP: 向量（512维）
        embedding = clip_image_to_512d(image_data)

        # 3) 写入 Redis
        image_id = uuid.uuid4().hex
        payload = {
            "userId": user_id,
            "imageId": image_id,
            "ossUrl": oss_url,
            "description": description,
            "embedding512": embedding,
        }

        redis_key = f"clip:image:{image_id}"
        _redis_client.set(redis_key, json.dumps(payload, ensure_ascii=False))
        # 同时维护 user 的索引集合，后续你按 userId 扫描会更快（避免 keys * 全库扫描）
        _redis_client.sadd(f"clip:user:{user_id}:image_ids", image_id)

        return (
            jsonify(
                {
                    "success": True,
                    "imageId": image_id,
                    "description": description,
                    "embeddingDim": 512,
                }
            ),
            200,
        )
    except ValueError as e:
        # 参数 / SSRF 校验失败属于客户端错误，不返回 500
        return jsonify({"success": False, "error": str(e)}), 400
    except Exception as e:
        print(f"/api/upload-image 执行失败: {e}")
        return jsonify({"success": False, "error": str(e)}), 500


@app.route("/api/search-image", methods=["POST"])
def search_image_api():
    """
    POST /api/search-image

    multipart/form-data:
    - userId: 必填
    - file: 可选（图搜图）
    - query: 可选（文搜图）

    逻辑：
    1) 读取 Redis: clip:user:{userId}:image_ids
    2) 再读取每个 clip:image:{imageId} 的缓存（包含 description, embedding512, ossUrl）
    3) 文搜图：先按关键词命中去匹配 description（>=0.3），全落空时用大模型做语义兜底
    4) 图搜图：file 抽取 CLIP 向量，与 embedding512 做余弦相似度，>0.7 按相似度倒序
    """
    try:
        user_id = _extract_user_id()
        query = _get_field_from_request("query")
        file_storage = request.files.get("file")

        is_image_search = file_storage is not None and getattr(file_storage, "filename", "") != ""
        is_text_search = query is not None and str(query).strip() != ""

        if not is_image_search and not is_text_search:
            return jsonify({"code": 400, "message": "file 或 query 至少需要一个", "data": []}), 400

        # 1) 读取用户图片ID集合
        user_key = f"clip:user:{user_id}:image_ids"
        image_ids = list(_redis_client.smembers(user_key) or [])
        if not image_ids:
            return jsonify({"code": 200, "message": "查询成功", "data": []}), 200

        # 2) 拉取缓存内容
        items = []
        for image_id in image_ids:
            try:
                raw = _redis_client.get(f"clip:image:{image_id}")
                if not raw:
                    continue
                obj = json.loads(raw)
                items.append(obj)
            except Exception:
                continue

        if not items:
            return jsonify({"code": 200, "message": "查询成功", "data": []}), 200

        results = []

        if is_image_search:
            image_data = file_storage.read()
            if not image_data:
                return jsonify({"code": 400, "message": "上传图片为空", "data": []}), 400

            query_vec = clip_image_to_512d(image_data)
            for obj in items:
                emb = obj.get("embedding512")
                if not isinstance(emb, list) or len(emb) != 512:
                    continue
                sim = cosine_similarity_512(query_vec, emb)
                if sim >= 0.7:
                    results.append(
                        {
                            "filePath": obj.get("ossUrl") or obj.get("filePath") or "",
                            "similarity": round(float(sim), 4),
                        }
                    )

        else:
            # 第一轮：关键词命中（快，且对"卫衣"这类精确词最准）
            for obj in items:
                desc = obj.get("description")
                if not desc:
                    continue
                sim = text_similarity(str(query), str(desc))
                if sim >= 0.3:
                    results.append(
                        {
                            "filePath": obj.get("ossUrl") or obj.get("filePath") or "",
                            "similarity": round(float(sim), 4),
                        }
                    )

            # 第二轮：关键词全落空时，用大模型做语义兜底（上衣 -> 卫衣）
            if not results:
                desc_items = [obj for obj in items if obj.get("description")]
                scores = llm_relevance_scores(
                    str(query), [str(obj.get("description")) for obj in desc_items]
                )
                for obj, score in zip(desc_items, scores):
                    if float(score) >= 0.6:
                        results.append(
                            {
                                "filePath": obj.get("ossUrl") or obj.get("filePath") or "",
                                "similarity": round(float(score), 4),
                            }
                        )

        results.sort(key=lambda x: x.get("similarity", 0.0), reverse=True)
        return jsonify({"code": 200, "message": "查询成功", "data": results}), 200
    except Exception as e:
        print(f"/api/search-image 执行失败: {e}")
        return jsonify({"code": 500, "message": "查询失败", "data": []}), 500

# 全局的agent智能体
deep_agent = None

llm = ChatTongyi(
    model_name="qwen3.7-plus",
    temperature=0.1,
    dashscope_api_key = API_KEY
)
# qwen3.7-plus 是多模态模型，但模型名不含 "vl"，
# ChatTongyi 会错误路由到纯文本端点，需强制使用 MultiModalConversation
llm.client = MultiModalConversation

@tool
def edit_image_tool(image_path: str, instruction: str) -> str:
    """编辑单张图片"
    输入本地图片地址路径与编辑指令   调用Dashscope的图像编辑模型生成新的URL
    返回JSON字符串: {"success": true, "url":"..."} 或 {"success": false, "error":"..."}
    """
    try:
        with open(image_path, "rb") as f:
            image_data = f.read()
        image_data_uri = process_image(image_data)

        messages = [
            {
                "role": "user",
                "content": [
                    {
                        "image": image_data_uri
                    },
                    {
                        "text": instruction
                    }
                ]
            }
        ]

        # 构建请求大模型的参数
        params = {
            "model": "qwen-image-2.0",
            "messages": messages,
            "api_key": API_KEY,
        }

        # 调用Dashscope编辑模型
        response = MultiModalConversation.call(**params)

        url = response['output']['choices'][0]['message']['content'][0]['image']
        return json.dumps({"success": True, "url": url}, ensure_ascii=False)
    except Exception as e:
        print(f"调用编辑模型报错:{e}")
        return json.dumps({"success": False, "error": f"{e}"}, ensure_ascii=False)


@tool
def merge_image_tool(image_path1: str, image_path2: str, instruction: str) -> str:
    """合并两张图片"
    输入两张本地图片地址路径与合并指令，调用Dashscope的图像编辑模型生成新的URL
    返回JSON字符串: {"success": true, "url":"..."} 或 {"success": false, "error":"..."}
    """
    try:
        with open(image_path1, "rb") as f:
            image_data1 = f.read()
        with open(image_path2, "rb") as f:
            image_data2 = f.read()

        image_data_uri1 = process_image(image_data1)
        image_data_uri2 = process_image(image_data2)

        # 多图输入：把两张图都放进同一个 user content 里
        messages = [
            {
                "role": "user",
                "content": [
                    {"image": image_data_uri1},
                    {"image": image_data_uri2},
                    {"text": instruction},
                ],
            }
        ]

        params = {
            "model": "qwen-image-2.0",
            "messages": messages,
            "api_key": API_KEY,
        }

        response = MultiModalConversation.call(**params)
        url = response["output"]["choices"][0]["message"]["content"][0]["image"]
        return json.dumps({"success": True, "url": url}, ensure_ascii=False)
    except Exception as e:
        print(f"调用合并模型报错:{e}")
        return json.dumps({"success": False, "error": f"{e}"}, ensure_ascii=False)


# 声明一下工具
skills_tools = [edit_image_tool, merge_image_tool]

# 创建agent
try:
    deep_agent = create_deep_agent(
        model=llm,
        tools=skills_tools,
        skills=["/skills/"],
        system_prompt=(
            "你是一个智能图片处理助手，你可以调用一个工具：\n"
            "- edit_image_tool：编辑单张图片 \n"
            "- merge_image_tool：合并两张图片 \n"
            "最终的输出格式JSON: {\"success\":true, \"url\":\"字符串类型\"} 或者 {\"success\":false, \"error\":\"字符串类型\"} "
        )
    )
    print("Agent 已经启用")
except Exception as e:
    print("Agent 未启用")
    deep_agent = None


# agent执行函数
def invoke_agent(param : str) -> dict:
    try:
        state = deep_agent.invoke(
            {
                "messages": [
                    {
                        "role": "user",
                        "content": param
                    }
                ]
            }
        )

        msg = (state or {}).get("messages") or []
        # 从后往前找第一条有文本内容的 AIMessage
        text_content = ""
        for m in reversed(msg):
            content = getattr(m, "content", None)
            if isinstance(content, list):
                for item in content:
                    if isinstance(item, dict) and "text" in item:
                        text_content += item["text"]
                    elif isinstance(item, str):
                        text_content += item
            elif isinstance(content, str):
                text_content = content
            if text_content.strip():
                break
        print(f"[agent调试] 提取到的文本: {repr(text_content[:500])}")
        # 去除 markdown 代码围栏 (```json ... ```)
        text_content = text_content.strip()
        if text_content.startswith("```"):
            lines = text_content.splitlines()
            # 去掉首行 ```json 和末行 ```
            if lines[0].startswith("```"):
                lines = lines[1:]
            if lines and lines[-1].strip().startswith("```"):
                lines = lines[:-1]
            text_content = "\n".join(lines).strip()
        # 清理 URL 值周围可能的反引号
        text_content = text_content.replace("`", "")
        obj = json.loads(text_content)
        return obj
    except Exception as e:
        print(f"执行agent函数出现异常{e}")
        return {"success": False, "error": f"执行agent函数失败{e}"}

# 操作图片的函数
def skill_image() -> str:
    try:
        if deep_agent is None:
            return ""
        instruction = request.form.get("instruction")
        if not instruction:
            return ""

        tmp_dir = tempfile.gettempdir()
        tmp_paths = []

        prompt_lines = [
            "你必须调用一个工具，并且只输出 JSON格式",
            f"instruction: {instruction}"
        ]

        # 兼容旧接口：单图编辑仍然使用 file 字段
        # 新增能力：如果传 file1 + file2，则走合并路径
        if "file1" in request.files and "file2" in request.files:
            data1 = request.files["file1"].read()
            data2 = request.files["file2"].read()
            p1 = os.path.join(tmp_dir, f"aiwear_{uuid.uuid4().hex}_1.bin")
            p2 = os.path.join(tmp_dir, f"aiwear_{uuid.uuid4().hex}_2.bin")
            with open(p1, "wb") as f:
                f.write(data1)
            with open(p2, "wb") as f:
                f.write(data2)
            tmp_paths.extend([p1, p2])
            prompt_lines.append(f"image_path1: {p1}")
            prompt_lines.append(f"image_path2: {p2}")
        else:
            data = request.files["file"].read()
            p = os.path.join(tmp_dir, f"aiwear_{uuid.uuid4().hex}.bin")
            with open(p, "wb") as f:
                f.write(data)
            tmp_paths.append(p)
            prompt_lines.append(f"image_path: {p}")
        out = invoke_agent("\n".join(prompt_lines))
        return out.get("url", "")
    except Exception as e:
        print(f"执行skill异常{e}")
        return ""

# 定义操作图片（编辑图片+合并图片）的接口路由
@app.route("/api/skill/image", methods = ["POST"])
def skill_image_api():
    try:
        out = skill_image()
        return jsonify(
            {
                "success": True,
                "url": out,
            }
        ), 200
    except Exception as e:
        print(f"调用skill处理失败{e}")
        return jsonify(
            {
                "success": False,
                "error": str(e)
            }
        ), 500


# 服务启动函数
# 安全修复：debug 默认关闭，仅当显式设置 FLASK_DEBUG=1 时才开启（本地调试用）
# 生产环境请使用 gunicorn 等 WSGI 服务器启动，不要使用 Flask 内置服务器
if __name__ == "__main__":
    debug_mode = os.getenv("FLASK_DEBUG", "0") == "1"
    host = os.getenv("FLASK_HOST", "0.0.0.0")
    port = int(os.getenv("FLASK_PORT", "5000"))
    print(f"AI服务启动成功！host={host}, port={port}, debug={debug_mode}")
    app.run(debug=debug_mode, host=host, port=port)