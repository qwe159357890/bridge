#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""收音机电台目录构建脚本（找Tab + wxhelper 在线收音机 合并清洗去重）

数据来源：
1. 找Tab · 电台随身听前端电台数据（references/zhaotab-radio/stations-*.js）：
   407 台，字段规整（地区 p、类别 c、频率 f、流地址 url、是否 HLS）。
2. 自有 wxhelper 在线收音机 constants.py（STATIONS 1588 台 + EXTRA_SOURCES 多源）：
   覆盖到县级市/区县台，字段为（省份, 城市, 名称, 频率, 播放地址）。
3. 找Tab 热门榜（references/zhaotab-radio/popular-*.json）：用于「精选」排序。

处理流程：
- 名称清洗：剥离 FM/AM 频率词、括号空壳、多余空白；wxhelper 名称去掉「省-」前缀，
  去掉「省+城市」冗余前缀，对纯通用台名（如「新闻广播」「交通广播」）补城市前缀。
- 频率解析：优先取频率字段；同时解析台名与流地址里的 FM/AM（如 FM93.4、AM 990、
  /am738.m3u8、/AM1206/）；数值频率 76~120 归 FM（MHz），500~1800 归 AM（kHz）。
- 类别推断：找Tab 直接取 c；wxhelper 按名称关键词推断（新闻/音乐/交通/经济/文艺/生活/
  综合/体育/戏曲），未命中归「综合」。
- 去重合并：
  1) 同一流地址（蜻蜓/喜马拉雅按频道 ID 归并 mp3 与 m3u8）视为同一台；
  2) 同地区 + 归一化台名相同视为同一台；
  3) 同地区 + 去后缀台名相同且唯一视为同一台；
  4) 同地区同频段同频率且台名存在包含关系视为同一台（仅唯一候选时）。
  命中后合并流源（URL 去重）、频率（去重），保留更规范名称与找Tab 类别。
- 排序：精选按热门榜顺序在前；其余按 地区顺序 → FM 频率升序 → AM 频率升序 →
  频道（无频率）→ 台名排序。
- 输出：
  1) data/radio/stations.json（后续原生资产使用）
  2) 注入 assets/design/收音机原型/收音机原型.html 的内置电台数据（紧凑格式）
"""
import argparse
import ast
import hashlib
import json
import re
import sys
from collections import Counter
from pathlib import Path
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_ZHAOTAB_JS = ROOT / "references" / "zhaotab-radio" / "stations-2026-12-17.js"
DEFAULT_POPULAR_JSON = ROOT / "references" / "zhaotab-radio" / "popular-2026-12-25.json"
DEFAULT_WXHELPER = Path(__file__).resolve().parents[3] / "wxhelper" / "center-server" / "pc-client" / "gui" / "widgets" / "在线收音机" / "constants.py"
DEFAULT_OUTPUT_JSON = ROOT / "data" / "radio" / "stations.json"
DEFAULT_ASSET_JSON = ROOT / "app" / "src" / "main" / "assets" / "radio" / "stations.json"
DEFAULT_SERVER_JSON = ROOT / "server" / "data" / "radio" / "stations.json"
DEFAULT_PROTOTYPE_HTML = ROOT / "assets" / "design" / "收音机原型" / "收音机原型.html"

REGION_ORDER = [
    "全国", "北京", "天津", "上海", "重庆", "河北", "山西", "内蒙古", "辽宁", "吉林",
    "黑龙江", "江苏", "浙江", "安徽", "福建", "江西", "山东", "河南", "湖北", "湖南",
    "广东", "广西", "海南", "四川", "贵州", "云南", "西藏", "陕西", "甘肃", "青海",
    "宁夏", "新疆", "香港", "澳门", "台湾", "其他",
]
CATEGORY_ORDER = ["新闻", "音乐", "交通", "综合", "生活", "经济", "文艺", "戏曲", "体育"]

FREQ_TOKEN_RE = re.compile(r"(?i)(?<![A-Za-z])(?:FM|AM)\s*\d{2,4}(?:\.\d+)?")
GENERIC_HEADS = (
    "新闻综合", "交通旅游", "交通文艺", "交通音乐", "新闻", "交通", "音乐", "文艺",
    "综合", "生活", "经济", "体育", "戏曲", "都市", "私家车", "乡村", "老年", "少儿",
    "教育", "旅游", "资讯", "民生", "故事", "农村", "城市", "健康", "时尚", "汽车",
    "经典", "动感", "公共", "科教", "文化", "娱乐", "影视", "法治",
    "之声", "县人民广播电台", "人民广播电台", "广播爱车",
)
CATEGORY_RULES = [
    ("新闻", ("新闻", "资讯", "时政", "民生", "新安", "早报", "晚报")),
    ("交通", ("交通", "路况", "汽车", "私家车", "出行", "高速")),
    ("体育", ("体育", "运动", "健身", "赛事")),
    ("戏曲", ("戏曲", "评书", "相声", "曲艺", "戏剧", "秦腔", "梆子", "粤剧", "潮剧", "越剧", "黄梅", "花鼓")),
    ("经济", ("经济", "财经", "商业", "股市", "证券", "理财")),
    ("文艺", ("文艺", "故事", "小说", "文学", "读书", "文化", "影视", "娱乐")),
    ("生活", ("生活", "健康", "老年", "少儿", "青少", "儿童", "亲子", "乡村", "农村", "农业", "时尚", "家居", "消费", "旅游", "文旅", "美食", "女性", "教育", "科普", "科教", "都市")),
    ("音乐", ("音乐", "金曲", "经典", "流行", "动感", "音乐台", "hit", "myfm", "my fm")),
    ("综合", ("综合", "城市", "公共", "人民广播", "广播电台", "频道", "广播")),
]
DOMAIN_LABELS = [
    ("satellitepull.cnr.cn", "央广卫星"),
    ("ngcdn", "央广官方"),
    ("cnlive.cnr.cn", "央广官方"),
    ("sk.cri.cn", "国际台官方"),
    ("qtfm.cn", "蜻蜓FM"),
    ("qingting.fm", "蜻蜓FM"),
    ("rscdn.ajmide.com", "阿基米德"),
    ("lzlive.vojs.cn", "江苏广电"),
    ("xmcdn.com", "喜马拉雅"),
    ("brtv-radiolive.rbc.cn", "北京广电"),
    ("hndt.com", "河南广电"),
    ("radio.pull.hebtv.com", "河北广电"),
    ("jlntv.cn", "吉林广电"),
    ("hljtv.com", "黑龙江广电"),
    ("iybtv.cn", "延边广电"),
    ("kelamayi.com.cn", "克拉玛依融媒"),
    ("juyun.tv", "聚云"),
    ("cztv", "浙江广电"),
    ("njgb.com", "南京广电"),
]


# 象征性频率夹具（无实际意义，保留给类型检查）
def norm_space(text: str) -> str:
    """压缩空白字符并去首尾空白与连接符"""
    return re.sub(r"\s+", " ", (text or "").replace("\u3000", " ")).strip(" -_·|—")


def strip_brackets_after_freq(text: str) -> str:
    """频率词被剥离后清理空括号"""
    text = re.sub(r"[（(]\s*[)）]", " ", text)
    return norm_space(text)


def parse_zhaotab_js(path: Path) -> list:
    """解析找Tab 前端 chunk 中的电台数组（JS 字面量转 JSON）"""
    raw = path.read_text(encoding="utf-8")
    m = re.search(r"l=\[(.*?)\],a=\{", raw, re.S)
    if not m:
        raise ValueError("未在找Tab 数据中找到电台数组")
    arr = "[" + m.group(1) + "]"
    arr = arr.replace("!0", "true").replace("!1", "false")
    arr = re.sub(r"([{,]\s*)([A-Za-z_]\w*)\s*:", r'\1"\2":', arr)
    data = json.loads(arr)
    if not isinstance(data, list) or not data:
        raise ValueError("找Tab 电台数组解析结果为空")
    return data


def load_wxhelper_constants(path: Path) -> tuple:
    """用 ast 安全读取 wxhelper constants.py 的 STATIONS 与 EXTRA_SOURCES"""
    text = path.read_text(encoding="utf-8")
    tree = ast.parse(text)
    values = {}
    for node in tree.body:
        if isinstance(node, ast.Assign) and len(node.targets) == 1 and isinstance(node.targets[0], ast.Name):
            name = node.targets[0].id
            if name in ("STATIONS", "EXTRA_SOURCES"):
                values[name] = ast.literal_eval(node.value)
    if "STATIONS" not in values:
        raise ValueError("未找到 STATIONS")
    return values["STATIONS"], values.get("EXTRA_SOURCES", {})


def norm_region(p: str) -> str:
    """地区归一化：央广/国际台 → 全国，未知地区 → 其他"""
    p = (p or "").strip()
    if p in ("央广", "国际台", "中央台"):
        return "全国"
    return p if p in REGION_ORDER else "其他"


def has_freq_token(text: str) -> bool:
    """是否含 FM/AM 频率词"""
    return bool(FREQ_TOKEN_RE.search(text or ""))


def clean_name_basic(name: str) -> str:
    """剥离 FM/AM 频率词并压缩空白（找Tab 与通用清洗）"""
    s = (name or "").replace("\u3000", " ")
    s = FREQ_TOKEN_RE.sub(" ", s)
    s = strip_brackets_after_freq(s)
    s = s.replace(" ,", ",").replace(" ，", "，")
    return norm_space(s)


def is_generic_name(name: str) -> bool:
    """判断是否为缺少地名的纯通用台名"""
    if not name or len(name) > 12:
        return False
    return name.startswith(GENERIC_HEADS)


def clean_wx_name(raw_name: str, region: str, city: str, province_cities: dict) -> str:
    """清洗 wxhelper 台名：去频率词、去省前缀、通用名补城市前缀"""
    s = clean_name_basic(raw_name)
    if region != "全国":
        # 去「山东-临淄…」式省前缀
        if region:
            s = re.sub(r"^" + re.escape(region) + r"\s*[-－—]\s*", "", s)
        # 去「山东东营生活广播」式省+市冗余前缀
        cities = sorted(province_cities.get(region, []), key=len, reverse=True)
        for c in cities:
            if c and s.startswith(region + c):
                s = s[len(region):]
                break
        # 纯通用名（无地名）补城市前缀
        if city and city not in s and region not in s and is_generic_name(s):
            s = city + s
    return norm_space(s)


def parse_freqs_from_text(text: str) -> list:
    """从台名/频率字段解析 FM/AM 频率"""
    out = []
    if not text:
        return out
    for m in re.finditer(r"(?i)(?<![A-Za-z])FM\s*(\d{2,3}(?:\.\d+)?)", text):
        v = float(m.group(1))
        if 76 <= v <= 120:
            out.append(("FM", v))
    for m in re.finditer(r"(?i)(?<![A-Za-z])AM\s*(\d{2,4})", text):
        v = int(m.group(1))
        if 500 <= v <= 1800:
            out.append(("AM", v))
    return out


def parse_freqs_from_name_heuristic(name: str) -> list:
    """从 wxhelper 台名中的数字频点补充解析 FM（如「枣庄93.4广播」「山东城市969广播」「山东都是101经济广播」）"""
    out = []
    if not name:
        return out
    # 带小数点的频点：93.4广播 / 96.9调频
    for m in re.finditer(r"(?<![\d.])(\d{2,3}\.\d)\s*(?:经济|生活|音乐|交通|新闻)?(?:广播|调频|之声)", name):
        v = float(m.group(1))
        if 87 <= v <= 108:
            out.append(("FM", v))
    # 3~4 位连写频点：969广播 → 96.9；1055广播 → 105.5；101经济广播 → 101.0
    for m in re.finditer(r"(?<![\d.])(\d{2,4})\s*(?:经济|生活|音乐|交通|新闻|综合|文艺|故事|私家车)?(?:广播|调频|之声)", name):
        v = int(m.group(1))
        if 87 <= v <= 108:
            out.append(("FM", float(v)))
        elif 870 <= v <= 1080:
            out.append(("FM", round(v / 10.0, 1)))
    return out


def parse_freqs_from_url(url: str) -> list:
    """从流地址路径解析 AM/FM 频点（如 /am738.m3u8、/AM1206/）"""
    out = []
    if not url:
        return out
    m = re.search(r"(?i)(?:^|[/_\-])am(\d{2,4})(?:[/._\-]|$)", url)
    if m:
        v = int(m.group(1))
        if 500 <= v <= 1800:
            out.append(("AM", v))
    m = re.search(r"(?i)(?:^|[/_\-])fm(\d{2,3}(?:\.\d+)?)(?:[/._\-]|$)", url)
    if m:
        v = float(m.group(1))
        if 76 <= v <= 120:
            out.append(("FM", v))
    return out


def parse_freq_field(freq_value) -> list:
    """解析 wxhelper 数值频率字段：76~120 FM MHz，500~1800 AM kHz"""
    out = []
    text = str(freq_value or "").strip()
    if not text:
        return out
    out.extend(parse_freqs_from_text(text))
    m = re.match(r"^(\d{2,4}(?:\.\d+)?)$", text)
    if m:
        v = float(m.group(1))
        if 76 <= v <= 120:
            out.append(("FM", v))
        elif 500 <= v <= 1800:
            out.append(("AM", int(v)))
    return out


def normalize_freqs(items) -> list:
    """频率去重、规范化并排序（FM 在前按数值，再 AM 按数值）"""
    seen = set()
    fm = []
    am = []
    for band, value in items:
        if band == "FM":
            v = round(float(value), 1)
            if 76 <= v <= 120 and ("FM", v) not in seen:
                seen.add(("FM", v))
                fm.append(("FM", v))
        elif band == "AM":
            v = int(round(float(value)))
            if 500 <= v <= 1800 and ("AM", v) not in seen:
                seen.add(("AM", v))
                am.append(("AM", v))
    fm.sort(key=lambda x: x[1])
    am.sort(key=lambda x: x[1])
    return fm + am


def infer_category(name: str) -> str:
    """按台名关键词推断类别"""
    low = (name or "").lower()
    for category, keywords in CATEGORY_RULES:
        if any(k.lower() in low for k in keywords):
            return category
    return "综合"


def source_label(url: str, fallback: str = "") -> str:
    """按域名匹配流源中文标签"""
    if fallback:
        return fallback
    host = urlparse(url).netloc.lower()
    for key, label in DOMAIN_LABELS:
        if key in host:
            return label
    return host or "未知来源"


def detect_format(url: str, hls_hint=None) -> str:
    """判断流格式（HLS / MP3）"""
    low = (url or "").lower()
    if hls_hint is True or ".m3u8" in low or "manifest" in low:
        return "HLS"
    if hls_hint is False:
        return "MP3"
    if ".mp3" in low:
        return "MP3"
    return "HLS" if low.endswith("m3u8") else "MP3"


def parse_bitrate(url: str) -> int:
    """从 URL 解析码率（如 /64k.mp3 → 64）"""
    m = re.search(r"(\d{2,3})k(?:bps)?", (url or "").lower())
    return int(m.group(1)) if m else 0


def stream_key(url: str) -> str:
    """生成流地址归并键（蜻蜓/喜马拉雅按频道 ID，其余按 host+path+query）"""
    u = (url or "").strip()
    m = re.search(r"(?i)(?:ls|lhttp(?:-hw)?)\.(?:qtfm\.cn|qingting\.fm)/live/(\d+)", u)
    if m:
        return "qt:" + m.group(1)
    m = re.search(r"(?i)live\.xmcdn\.com/live/(\d+)", u)
    if m:
        return "xm:" + m.group(1)
    p = urlparse(u)
    host = p.netloc.lower()
    path = p.path.rstrip("/")
    return host + path + (("?" + p.query) if p.query else "")


def norm_match_name(name: str) -> str:
    """用于匹配去重的归一化台名（去标点、品牌前缀与台号）"""
    s = clean_name_basic(name).lower()
    # 先剥离品牌前缀与台号（如 CNR-3 / BRTV / CMG / 央广），再清标点
    s = re.sub(r"^(中央广播电视总台|中国国际广播电台|国际台|央广|brtv|cnr|cri|cmg)\s*[-－—]?\s*\d*\s*", "", s)
    s = re.sub(r"[\s\-_·•|（）()【】\[\]《》<>:：,，.。!！?？\"'“”‘’/\\]", "", s)
    s = s.replace("音乐体育", "音体")
    return s


def norm_core_name(name: str) -> str:
    """去机构词与尾缀的核心台名（用于宽松匹配）"""
    s = norm_match_name(name)
    s = s.replace("广播电视台", "").replace("人民广播电台", "").replace("广播电台", "")
    s = re.sub(r"(广播|电台|之声|频率|频道|台)+$", "", s)
    return s


class StationBuilder:
    """电台对象与索引管理"""

    def __init__(self):
        self.stations = []
        self.by_stream = {}
        self.by_region_name = {}
        self.by_region_core = {}
        self.by_region_freq = {}
        self.stats = Counter()

    def new_station(self, name, region, city, category, freqs, sources, origin):
        st = {
            "name": name,
            "region": region,
            "city": city or "",
            "category": category,
            "freqs": normalize_freqs(freqs),
            "sources": [],
            "origins": {origin},
        }
        for src in sources:
            self.add_source(st, src)
        return st

    def add_source(self, st, src):
        """向电台追加流源（URL 去重）"""
        url = (src.get("url") or "").strip()
        if not url.startswith(("http://", "https://")):
            return
        if any(s["url"] == url for s in st["sources"]):
            return
        st["sources"].append({
            "label": src.get("label") or source_label(url),
            "format": src.get("format") or detect_format(url, src.get("hls")),
            "bitrate": src.get("bitrate") if src.get("bitrate") is not None else parse_bitrate(url),
            "url": url,
        })

    def merge_into(self, target, other):
        """把 other 的频率与流源合并进 target，并把别名补进索引"""
        target["freqs"] = normalize_freqs(list(target["freqs"]) + list(other["freqs"]))
        for src in other["sources"]:
            self.add_source(target, src)
        target["origins"] |= other["origins"]
        if not target.get("city") and other.get("city"):
            target["city"] = other["city"]
        # 若目标为 wxhelper 单源且名称更短/更差，可替换为更规范的名称
        if "zhaotab" not in target["origins"] and "zhaotab" in other["origins"]:
            target["name"] = other["name"]
            target["category"] = other["category"]
            self.stats["replace_name_with_zhaotab"] += 1
        # 合并后把 other 的流地址/台名/频率作为别名补入索引，避免后续条目漏配
        self.index_station(
            target,
            names=[other["name"], target["name"]],
            sources=other["sources"] + target["sources"],
            freqs=other["freqs"],
        )

    def index_station(self, st, names=None, sources=None, freqs=None):
        """把电台的流地址、台名别名、频率写入匹配索引"""
        for src in (sources if sources is not None else st["sources"]):
            self.by_stream.setdefault(stream_key(src["url"]), st)
        for nm in (names if names is not None else [st["name"]]):
            if not nm:
                continue
            self.by_region_name.setdefault((st["region"], norm_match_name(nm)), st)
            core = norm_core_name(nm)
            if core:
                lst = self.by_region_core.setdefault((st["region"], core), [])
                if st not in lst:
                    lst.append(st)
        for band, value in (freqs if freqs is not None else st["freqs"]):
            lst = self.by_region_freq.setdefault((st["region"], band, value), [])
            if st not in lst:
                lst.append(st)

    def register(self, st):
        self.stations.append(st)
        self.index_station(st)

    def find_match(self, region, name, freqs, stream_keys=None):
        """按优先级查找已存在的同台对象

        注意：不能仅凭流地址相同就合并（wxhelper 数据里存在不同台共用同一
        蜻蜓/喜马拉雅流地址的情况，只按 URL 合并会把不同电台并成一台、堆出
        十几二十个源）；必须至少满足「同地区 + 台名一致/核心名一致/频率+包含」，
        或「同地区 + 同流地址 + 台名包含 / 同英文品牌 Plus」。
        """
        key = norm_match_name(name)
        if (region, key) in self.by_region_name:
            return self.by_region_name[(region, key)], "name"
        core = norm_core_name(name)
        if core:
            cands = self.by_region_core.get((region, core), [])
            uniq = list({id(c): c for c in cands}.values())
            if len(uniq) == 1:
                return uniq[0], "core"
        # 同地区 + 同流地址 + 台名存在包含关系（或均为英文 Plus 品牌）
        for sk in (stream_keys or []):
            cand = self.by_stream.get(sk)
            if cand is None or cand["region"] != region:
                continue
            a = norm_match_name(cand["name"])
            b = key
            if (len(a) >= 3 and len(b) >= 3 and (a in b or b in a)) or ("plus" in a and "plus" in b):
                return cand, "stream+similar"
        # 同地区同频段同频率 + 台名包含
        if freqs:
            for band, value in freqs:
                cands = self.by_region_freq.get((region, band, value), [])
                uniq = list({id(c): c for c in cands}.values())
                hits = []
                for c in uniq:
                    cn = norm_match_name(c["name"])
                    if len(cn) >= 3 and len(key) >= 3 and (cn in key or key in cn):
                        hits.append(c)
                if len(hits) == 1:
                    return hits[0], "freq+contains"
        return None, ""

    def add_zt_station(self, row):
        """处理找Tab 单台并入库或合并"""
        name = clean_name_basic(row.get("name", ""))
        region = norm_region(row.get("p", ""))
        category = row.get("c") if row.get("c") in CATEGORY_ORDER else infer_category(name)
        url = (row.get("url") or "").strip()
        freqs = []
        freqs.extend(parse_freqs_from_text(row.get("f") or ""))
        freqs.extend(parse_freqs_from_text(row.get("name") or ""))
        freqs.extend(parse_freqs_from_url(url))
        freqs = normalize_freqs(freqs)
        sources = [{
            "label": source_label(url),
            "format": detect_format(url, row.get("hls")),
            "bitrate": parse_bitrate(url),
            "url": url,
        }]
        sk = stream_key(url)
        target, reason = self.find_match(region, name, freqs, [sk])
        if target is not None:
            self.merge_into(target, {"name": name, "region": region, "city": "", "category": category,
                                     "freqs": freqs, "sources": sources, "origins": {"zhaotab"}})
            self.stats["zt_merged_" + reason] += 1
            return
        st = self.new_station(name, region, "", category, freqs, sources, "zhaotab")
        self.register(st)
        self.stats["zt_added"] += 1

    def add_wx_station(self, province, city, raw_name, freq_value, url, extras, province_cities):
        """处理 wxhelper 单台并入库或合并"""
        region = norm_region(province)
        name = clean_wx_name(raw_name, region, city, province_cities)
        if not name:
            name = clean_name_basic(raw_name)
        freqs = []
        freqs.extend(parse_freqs_from_text(raw_name))
        freqs.extend(parse_freq_field(freq_value))
        freqs.extend(parse_freqs_from_name_heuristic(raw_name))
        freqs.extend(parse_freqs_from_url(url))
        freqs = normalize_freqs(freqs)
        category = infer_category(name)
        sources = [{
            "label": source_label(url),
            "format": detect_format(url),
            "bitrate": parse_bitrate(url),
            "url": url,
        }]
        for label, extra_url in (extras or []):
            extra_url = (extra_url or "").strip()
            if extra_url.startswith(("http://", "https://")):
                sources.append({
                    "label": label or source_label(extra_url),
                    "format": detect_format(extra_url),
                    "bitrate": parse_bitrate(extra_url),
                    "url": extra_url,
                })
        stream_keys = [stream_key(s["url"]) for s in sources]
        target, reason = self.find_match(region, name, freqs, stream_keys)
        if target is not None:
            self.merge_into(target, {"name": name, "region": region, "city": city, "category": category,
                                     "freqs": freqs, "sources": sources, "origins": {"wxhelper"}})
            self.stats["wx_merged_" + reason] += 1
            return
        st = self.new_station(name, region, city, category, freqs, sources, "wxhelper")
        self.register(st)
        self.stats["wx_added"] += 1


def build_catalog(zt_rows, wx_stations, wx_extras, popular_names):
    """合并清洗生成最终目录"""
    province_cities = {}
    for province, city, *_ in wx_stations:
        province_cities.setdefault(province, set()).add(city)

    builder = StationBuilder()

    # 预计算 wxhelper 主源/补充源的归属，过滤被错误跨台复用的 EXTRA_SOURCES
    def wx_identity(province, city, raw_name):
        region = norm_region(province)
        display = clean_wx_name(raw_name, region, city, province_cities)
        return region, norm_match_name(display)

    main_key_owners = {}
    for province, city, raw_name, _freq, url in wx_stations:
        if not (url or "").startswith(("http://", "https://")):
            continue
        ident = wx_identity(province, city, raw_name)
        main_key_owners.setdefault(stream_key(url), set()).add(ident)
    extra_key_owners = {}
    for key, extras in wx_extras.items():
        parts = key.split("|", 2)
        if len(parts) != 3:
            continue
        province, city, raw_name = parts
        ident = wx_identity(province, city, raw_name)
        for _label, extra_url in (extras or []):
            if extra_url:
                extra_key_owners.setdefault(stream_key(extra_url), set()).add(ident)

    # 1. 找Tab 数据为骨架
    for row in zt_rows:
        builder.add_zt_station(row)
    zt_total = len(builder.stations)
    # 2. wxhelper 补充并合并
    for station in wx_stations:
        province, city, name, freq_value, url = station
        key = f"{province}|{city}|{name}"
        ident = wx_identity(province, city, name)
        main_sk = stream_key(url)
        filtered_extras = []
        for label, extra_url in (wx_extras.get(key, []) or []):
            if not (extra_url or "").startswith(("http://", "https://")):
                continue
            sk = stream_key(extra_url)
            # EXTRA_SOURCES 中大量补充源由「同名不同城市」串台产生（如各市交通广播
            # 都挂上山东交通广播的流）。只保留与主源同频道（mp3↔m3u8 互补格式）的
            # 补充源，其余一律丢弃，保证每个台的流源确实属于该台。
            if sk != main_sk:
                builder.stats["extras_dropped_mismatch"] += 1
                continue
            builder.stats["extras_kept"] += 1
            filtered_extras.append((label, extra_url))
        builder.add_wx_station(province, city, name, freq_value, url, filtered_extras, province_cities)

    stations = builder.stations
    # 过滤异常
    valid = []
    for st in stations:
        st["sources"] = [s for s in st["sources"] if s["url"].startswith(("http://", "https://"))]
        if not st["name"] or not st["sources"]:
            builder.stats["dropped_invalid"] += 1
            continue
        if st["region"] not in REGION_ORDER:
            st["region"] = "其他"
        if st["category"] not in CATEGORY_ORDER:
            st["category"] = infer_category(st["name"])
        valid.append(st)
    stations = valid

    # 最终去重：同一归一化台名且共享流地址（跨地区重复收录/错误地区）合并保留先出现者
    by_norm_stream = {}
    deduped = []
    for st in stations:
        target = None
        for src in st["sources"]:
            key = (norm_match_name(st["name"]), stream_key(src["url"]))
            if key in by_norm_stream and by_norm_stream[key] is not st:
                target = by_norm_stream[key]
                break
        if target is not None:
            builder.merge_into(target, st)
            builder.stats["final_cross_region_merged"] += 1
            for src in target["sources"]:
                by_norm_stream.setdefault((norm_match_name(target["name"]), stream_key(src["url"])), target)
            continue
        for src in st["sources"]:
            by_norm_stream.setdefault((norm_match_name(st["name"]), stream_key(src["url"])), st)
        deduped.append(st)
    stations = deduped

    # 3. 精选（热门榜匹配）
    def find_by_name(display_name, prefer_zt=True):
        target_key = norm_match_name(clean_name_basic(display_name))
        target_core = norm_core_name(clean_name_basic(display_name))
        exact = [s for s in stations if norm_match_name(s["name"]) == target_key]
        if not exact and target_core:
            exact = [s for s in stations if norm_core_name(s["name"]) == target_core]
        if not exact:
            return None
        if len(exact) == 1:
            return exact[0]
        if prefer_zt:
            zt_hits = [s for s in exact if "zhaotab" in s["origins"]]
            if zt_hits:
                return zt_hits[0]
        return exact[0]

    curated = []
    curated_ids = set()
    for pop_name in popular_names:
        hit = find_by_name(pop_name)
        if hit is not None and id(hit) not in curated_ids:
            curated_ids.add(id(hit))
            curated.append(hit)
    fallback_names = [
        "音乐之声", "中国之声", "上海经典金曲广播", "环球资讯广播", "上海流行音乐广播 动感101",
        "上海新闻广播", "上海戏剧曲艺广播", "北京音乐广播", "北京交通广播", "广东音乐之声",
        "临沂交通旅游广播", "经济之声", "NEWS Plus AM846", "中国交通广播", "文艺之声",
    ]
    for fb in fallback_names:
        hit = find_by_name(fb, prefer_zt=False)
        if hit is not None and id(hit) not in curated_ids:
            curated_ids.add(id(hit))
            curated.append(hit)

    region_rank = {r: i for i, r in enumerate(REGION_ORDER)}

    def rest_sort_key(st):
        fms = sorted(v for b, v in st["freqs"] if b == "FM")
        ams = sorted(v for b, v in st["freqs"] if b == "AM")
        if fms:
            band_sort = (0, fms[0])
        elif ams:
            band_sort = (1, ams[0])
        else:
            band_sort = (2, 0)
        return (region_rank.get(st["region"], 99), band_sort[0], band_sort[1], norm_match_name(st["name"]))

    rest = [s for s in stations if id(s) not in curated_ids]
    rest.sort(key=rest_sort_key)
    final = curated + rest

    # 4. ID 与输出结构
    used_ids = set()
    output = []
    for idx, st in enumerate(final):
        base = f"{st['region']}|{norm_match_name(st['name'])}"
        sid = "r" + hashlib.md5(base.encode("utf-8")).hexdigest()[:10]
        if sid in used_ids:
            sid = sid + str(idx)
        used_ids.add(sid)
        st["id"] = sid
        st["curated"] = 1 if idx < len(curated) else 0
        output.append(st)

    # 初始化状态（上次电台、收藏、最近）
    def pick_id(name, fallback_index=0):
        hit = find_by_name(name, prefer_zt=False)
        if hit is not None:
            for st in output:
                if st is hit:
                    return st["id"]
        return output[fallback_index]["id"]

    init = {
        "selected": pick_id("上海经典金曲广播"),
        "favorites": [pick_id("中国之声"), pick_id("上海流行音乐广播 动感101")],
        "recent": [pick_id("中国之声"), pick_id("北京音乐广播")],
    }

    # 5. 统计
    stats = dict(builder.stats)
    stats["zt_input"] = len(zt_rows)
    stats["wx_input"] = len(wx_stations)
    stats["after_zt"] = zt_total
    stats["final_total"] = len(output)
    stats["curated"] = len(curated)
    stats["by_region"] = Counter(s["region"] for s in output)
    stats["by_category"] = Counter(s["category"] for s in output)
    stats["fm_stations"] = sum(1 for s in output if any(b == "FM" for b, _ in s["freqs"]))
    stats["am_stations"] = sum(1 for s in output if any(b == "AM" for b, _ in s["freqs"]))
    stats["dual_stations"] = sum(1 for s in output if len({b for b, _ in s["freqs"]}) == 2)
    stats["channel_stations"] = sum(1 for s in output if not s["freqs"])
    stats["multi_source"] = sum(1 for s in output if len(s["sources"]) >= 2)
    stats["origin_zt_only"] = sum(1 for s in output if s["origins"] == {"zhaotab"})
    stats["origin_wx_only"] = sum(1 for s in output if s["origins"] == {"wxhelper"})
    stats["origin_both"] = sum(1 for s in output if len(s["origins"]) >= 2)
    # 最终文件中的重名 / 重流检查
    dup_names = Counter((s["region"], norm_match_name(s["name"])) for s in output)
    stats["dup_region_name_groups"] = sum(1 for k, v in dup_names.items() if v > 1)
    all_streams = Counter(stream_key(src["url"]) for s in output for src in s["sources"])
    stats["dup_stream_groups"] = sum(1 for k, v in all_streams.items() if v > 1)
    stats["curated_names"] = [(s["name"], s["region"]) for s in output[:len(curated)]]
    return output, init, stats


def _pinyin_fields(name: str) -> tuple:
    """生成台名的全拼与首字母（供客户端拼音搜索使用，缺失 pypinyin 时抛错）"""
    try:
        from pypinyin import lazy_pinyin, Style
    except Exception as exc:  # noqa: BLE001
        raise RuntimeError(
            "缺少 pypinyin 依赖，无法生成拼音搜索字段；请先安装：pip install pypinyin"
        ) from exc
    clean = clean_name_basic(name)
    full = "".join(lazy_pinyin(clean, style=Style.NORMAL)).lower()
    initials = "".join(lazy_pinyin(clean, style=Style.FIRST_LETTER)).lower()
    full = "".join(ch for ch in full if "a" <= ch <= "z")
    initials = "".join(ch for ch in initials if "a" <= ch <= "z")
    return full, initials


def save_json(output, init, stats, path: Path):
    """保存原生数据文件（含拼音搜索字段）"""
    station_rows = []
    for s in output:
        pinyin, py_init = _pinyin_fields(s["name"])
        station_rows.append({
            "id": s["id"],
            "name": s["name"],
            "pinyin": pinyin,
            "pyInit": py_init,
            "freqs": [[b, v] for b, v in s["freqs"]],
            "region": s["region"],
            "city": s["city"],
            "category": s["category"],
            "curated": s["curated"],
            "sources": s["sources"],
            "origins": sorted(s["origins"]),
        })
    data = {
        "updatedAt": "2026-12-25",
        "regionOrder": REGION_ORDER,
        "categories": CATEGORY_ORDER,
        "init": init,
        "stats": {
            "total": len(output),
            "curated": stats["curated"],
            "fm": stats["fm_stations"],
            "am": stats["am_stations"],
            "dual": stats["dual_stations"],
            "channel": stats["channel_stations"],
            "multiSource": stats["multi_source"],
        },
        "stations": station_rows,
    }
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    return len(path.read_bytes())


def sync_catalog_copies(source: Path, targets: list):
    """把生成的目录同步到 App assets 与服务端数据目录"""
    data = source.read_bytes()
    for target in targets:
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(data)
        print(f"已同步目录副本：{target}（{len(data) / 1024:.1f} KB）")


def build_js_block(output, init):
    """生成注入原型的紧凑 JS 数据块"""
    rows = []
    for s in output:
        freqs = [[b, v] for b, v in s["freqs"]]
        sources = [[src["label"], src["format"], src["bitrate"], src["url"]] for src in s["sources"]]
        rows.append([s["id"], s["name"], freqs, s["region"], s["city"], s["category"], s["curated"], sources])
    catalog = {"updatedAt": "2026-12-25", "stations": rows}
    catalog_json = json.dumps(catalog, ensure_ascii=False, separators=(",", ":"))
    init_json = json.dumps(init, ensure_ascii=False, separators=(",", ":"))
    region_json = json.dumps(REGION_ORDER, ensure_ascii=False)
    cat_json = json.dumps(CATEGORY_ORDER, ensure_ascii=False)
    return f"""  /* ===== 以下数据由 tools/radio/build_radio_catalog.py 自动生成，勿手改 ===== */
  const RADIO_CATALOG = {catalog_json};
  const RADIO_INIT = {init_json};
  const STATIONS = RADIO_CATALOG.stations.map(function (row, idx) {{
    return {{
      id: row[0],
      name: row[1],
      freqs: row[2].map(function (f) {{ return {{ band: f[0], value: f[1] }}; }}),
      region: row[3],
      city: row[4],
      category: row[5],
      curated: row[6] === 1,
      sources: row[7].map(function (s) {{
        return {{ label: s[0], format: s[1], bitrate: s[2], url: s[3] }};
      }})
    }};
  }});
  let channelSeq = 0;
  STATIONS.forEach(function (s, idx) {{
    s.order = idx;
    if (s.freqs.length === 0) {{
      channelSeq++;
      s.channel = String(channelSeq).padStart(2, '0');
    }} else {{
      s.channel = '';
    }}
    s.sources.forEach(function (src, i) {{
      src.tag = i === 0 ? '主源' : '备用';
    }});
  }});
  const STATION_MAP = new Map(STATIONS.map(function (s) {{ return [s.id, s]; }}));
  const REGION_ORDER = {region_json};
  const CATEGORY_ORDER = {cat_json};
  const REGIONS = REGION_ORDER.filter(function (r) {{ return STATIONS.some(function (s) {{ return s.region === r; }}); }});
  const CATEGORIES = CATEGORY_ORDER.filter(function (c) {{ return STATIONS.some(function (s) {{ return s.category === c; }}); }});
"""


def inject_prototype(html_path: Path, js_block: str):
    """把生成的目录数据块注入原型 HTML（替换旧数据段）"""
    html = html_path.read_text(encoding="utf-8")
    start_pat = re.compile(
        r"  /\* ===== 以下数据由 tools/radio/build_radio_catalog\.py 自动生成，勿手改 ===== \*/"
        r"|  /\* ========== 电台数据（原型演示数据，结构与真实目录一致） ========== \*/"
    )
    end_pat = re.compile(r"\n  const STATUS_TEXT = \{")
    m_start = start_pat.search(html)
    m_end = end_pat.search(html)
    if not m_start or not m_end or m_end.start() < m_start.start():
        raise ValueError("原型 HTML 未找到旧数据段边界")
    new_html = html[:m_start.start()] + js_block + html[m_end.start():]
    html_path.write_text(new_html, encoding="utf-8")
    return len(new_html.encode("utf-8"))


def load_popular(path: Path) -> list:
    """读取找Tab 热门榜台名列表"""
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
        names = data.get("data", {}).get("names", [])
        return [n for n in names if isinstance(n, str)]
    except Exception as e:
        print(f"[警告] 读取热门榜失败，使用空列表：{e}", file=sys.stderr)
        return []


def main():
    parser = argparse.ArgumentParser(description="收音机电台目录构建（找Tab + wxhelper 合并清洗去重）")
    parser.add_argument("--zhaotab-js", type=Path, default=DEFAULT_ZHAOTAB_JS)
    parser.add_argument("--wxhelper", type=Path, default=DEFAULT_WXHELPER)
    parser.add_argument("--popular-json", type=Path, default=DEFAULT_POPULAR_JSON)
    parser.add_argument("--output-json", type=Path, default=DEFAULT_OUTPUT_JSON)
    parser.add_argument("--prototype-html", type=Path, default=DEFAULT_PROTOTYPE_HTML)
    parser.add_argument("--no-inject", action="store_true", help="仅生成 JSON，不注入原型 HTML")
    args = parser.parse_args()

    zt_rows = parse_zhaotab_js(args.zhaotab_js)
    wx_stations, wx_extras = load_wxhelper_constants(args.wxhelper)
    popular_names = load_popular(args.popular_json)

    output, init, stats = build_catalog(zt_rows, wx_stations, wx_extras, popular_names)
    json_size = save_json(output, init, stats, args.output_json)
    sync_catalog_copies(args.output_json, [DEFAULT_ASSET_JSON, DEFAULT_SERVER_JSON])
    js_block = build_js_block(output, init)
    print(f"目录生成完成：{len(output)} 台（找Tab {stats['zt_input']} → wxhelper {stats['wx_input']}）")
    print(f"合并统计：{ {k: v for k, v in stats.items() if k not in ('by_region','by_category','curated_names')} }")
    print(f"地区分布：{dict(stats['by_region'])}")
    print(f"类别分布：{dict(stats['by_category'])}")
    print(f"频段：FM {stats['fm_stations']} 台 / AM {stats['am_stations']} 台 / 双频 {stats['dual_stations']} 台 / 频道 {stats['channel_stations']} 台")
    print(f"多流源：{stats['multi_source']} 台；仅找Tab {stats['origin_zt_only']} / 仅wxhelper {stats['origin_wx_only']} / 双方都有 {stats['origin_both']}")
    print(f"JSON 大小：{json_size / 1024:.1f} KB → {args.output_json}")
    print("精选电台：" + "、".join(f"{n}({r})" for n, r in stats["curated_names"]))
    print(f"初始状态：{init}")

    if not args.no_inject:
        size = inject_prototype(args.prototype_html, js_block)
        print(f"已注入原型 HTML：{size / 1024:.1f} KB → {args.prototype_html}")


if __name__ == "__main__":
    main()
