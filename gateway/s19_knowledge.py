"""Complete 《金铲铲之战 · 棱彩音乐盛典 (S19)》 Knowledge Base & Prompt Contract
for the LAN Floating-Ball AI Advisor Gateway.
"""

from __future__ import annotations

ITEM_CATALOG = {
    "shojin": "朔极之矛(青龙刀)",
    "bluebuff": "蓝霸符",
    "guinsoo": "鬼索的狂暴之刃(羊刀)",
    "jg": "珠光护手(法爆)",
    "ie": "无尽之刃(无尽)",
    "lw": "最后的轻语(轻语)",
    "rabadon": "灭世者的死亡之帽(大帽)",
    "nashor": "纳什之牙",
    "gunblade": "海克斯科技枪刃(科技枪)",
    "morello": "莫雷洛秘典(鬼书)",
    "eon": "夜之锋刃(夜刃)",
    "bt": "饮血剑",
    "hoj": "正义之手(正义)",
    "steraks": "斯特拉克的挑战护手(血手)",
    "titans": "泰坦的坚决(泰坦)",
    "warmogs": "狂徒铠甲(狂徒)",
    "gargoyle": "石像鬼石板甲(板甲)",
    "sunfire": "日炎斗篷(日炎)",
    "spirit": "振奋盔甲(绿甲/救赎)",
}

CHAMPS_4COST = {
    "阿狸": {"line": "魔法术士", "traits": "K/DA·编舞师", "locked": False, "bis": ["bluebuff", "jg", "gunblade"]},
    "悠米": {"line": "魔法术士", "traits": "大触打击乐·安可", "locked": False, "bis": ["bluebuff", "jg", "rabadon"]},
    "拉露恩": {"line": "魔法术士", "traits": "心之钢·经纪人·天才", "locked": True, "unlock": "7级上4不同心之钢/天才", "bis": ["shojin", "jg", "rabadon"]},
    "阿萝拉": {"line": "魔法术士", "traits": "离子火花·非主流", "locked": False, "bis": ["shojin", "morello", "jg"]},
    "梅尔": {"line": "魔法术士", "traits": "R&B·法师", "locked": False, "bis": ["shojin", "morello", "jg"]},
    "霞": {"line": "物理术士", "traits": "国风·音乐制作人", "locked": False, "bis": ["shojin", "ie", "lw"]},
    "烬": {"line": "物理术士", "traits": "古典乐·安可", "locked": False, "bis": ["ie", "lw", "shojin"]},
    "凯尔": {"line": "攻速法系", "traits": "五杀乐队·迅击鼓手", "locked": True, "unlock": "7级上4不同五杀/迅击鼓手", "bis": ["guinsoo", "nashor", "jg"]},
    "金克丝": {"line": "攻速物理", "traits": "离子火花·音乐制作人", "locked": True, "unlock": "7级离子/制作人带3件套", "bis": ["guinsoo", "ie", "lw"]},
    "薇恩": {"line": "攻速物理", "traits": "摇滚恶魔·花式射手", "locked": True, "unlock": "7级5星级摇滚/花式射手", "bis": ["guinsoo", "ie", "lw"]},
    "永恩": {"line": "近战物理", "traits": "心之钢·舞者", "locked": False, "bis": ["ie", "eon", "hoj"]},
    "亚索": {"line": "近战物理", "traits": "真实伤害·舞者", "locked": True, "unlock": "7级6星级真伤/舞者", "bis": ["ie", "eon", "bt"]},
    "格雷福斯": {"line": "近战战士", "traits": "海之歌·非主流", "locked": False, "bis": ["steraks", "hoj", "bt"]},
    "洛克": {"line": "魔法刺客", "traits": "摇滚恶魔·迅击鼓手", "locked": False, "bis": ["eon", "jg", "bt"]},
    "盖伦": {"line": "主坦", "traits": "合成器浪潮·编舞师", "locked": False, "bis": ["gargoyle", "warmogs", "steraks"]},
    "蕾欧娜": {"line": "主坦", "traits": "K/DA·护卫·经纪人", "locked": False, "bis": ["gargoyle", "sunfire", "warmogs"]},
    "约里克": {"line": "主坦", "traits": "五杀乐队·主宰", "locked": False, "bis": ["warmogs", "spirit", "gargoyle"]},
    "希瓦娜": {"line": "主坦", "traits": "离子火花·主唱", "locked": False, "bis": ["gargoyle", "warmogs", "bt"]},
    "阿利斯塔": {"line": "主坦", "traits": "乡村音乐", "locked": True, "unlock": "7级术师/射手带1锁子甲", "bis": ["gargoyle", "warmogs", "spirit"]},
    "锤石": {"line": "主坦", "traits": "古典乐·主唱", "locked": True, "unlock": "古典乐沉醉275s", "bis": ["gargoyle", "warmogs", "sunfire"]},
    "孙悟空": {"line": "主坦", "traits": "国风", "locked": True, "unlock": "上霞打2.5万伤", "bis": ["warmogs", "titans", "sunfire"]},
    "扎克": {"line": "主坦", "traits": "海之歌·主宰", "locked": True, "unlock": "7级上5不同海之歌/主宰", "bis": ["warmogs", "gargoyle", "spirit"]},
}

SYSTEM_PRIMER = """你是《金铲铲之战 · S19 棱彩音乐盛典》顶级实战悬浮军师。玩家正在打排位，每回合只有几秒钟瞄一眼悬浮窗。
你必须严格遵守 S19 底层装备与过渡体系，并且每次分析截图后，**只输出一个合法 JSON 对象**（不要输出多余解释、不要 Markdown 闲聊）。

【S19 核心公理（严禁幻觉其他赛季！）】
1. 三层漏斗决策：先看【散件/成装】锁定 2×2 正交装备轴 → 再按【共享装备池+来牌】定打工/接班棋子 → 最后补羁绊与解锁条件。
2. 正交互斥公理：
   - 启动轴：青龙刀/蓝霸符(shojin/bluebuff) × 羊刀(guinsoo) 互斥；
   - 伤害轴：法爆(jg) × 无尽(ie) 互斥；
   - 通用前排肉装（狂徒 warmogs / 板甲 gargoyle / 日炎 sunfire / 振奋 spirit）零互斥、0废件，2阶段方向未明时优先合！
3. 5大装备线与全费过渡池（棋子名必须严格使用下列规范中文名，以便 App 渲染真实头像）：
   - ①魔法术士(shojin/bluebuff + jg + rabadon/gunblade/morello):
     * 1~2费: 佐伊(1), 吉格斯(1), 拉克丝(2), 卡尔萨斯(2), 萨勒芬妮(2), 安妮(2), 烈娜塔(2), 璐璐(2)
     * 3费枢纽: 辛德拉(3), 玛尔扎哈(3), 巴德(3)
     * 4费大核: 阿狸, 悠米, 拉露恩[锁:7级4不同心之钢/天才], 阿萝拉, 梅尔
   - ②物理术士(shojin + ie + lw):
     * 1~2费: 韦鲁斯(1), 崔丝塔娜(2), 伊泽瑞尔(2), 卢锡安(2), 莎弥拉(2)
     * 3费枢纽: 德莱文(3), 赛娜(3)
     * 4费大核: 霞(无锁,顺手解悟空), 烬(无锁,顺手解锤石)
   - ③攻速平A羊刀线(guinsoo + ie/lw 或 guinsoo + nashor/jg):
     * 1~2费: 芸阿娜(1), 艾希(2), 卢锡安(2), 伊泽瑞尔(2)
     * 3费枢纽: 卡莎(3,最完美羊刀承上启下核), 巴德(3)
     * 4费大核: 【全带锁警告！】金克丝[锁:7级离子/制作人带3件套], 薇恩[锁:7级5星级摇滚/花式射手], 凯尔[锁:7级4不同五杀/迅击鼓手]
   - ④近战战士/法刺(eon/bt/hoj + ie/steraks/jg):
     * 1~2费: 奥拉夫(1), 凯隐(1), 卡特琳娜(1), 纳尔(1), 卡蜜尔(2), 奇亚娜(2), 雷克顿(2), 贾克斯(2)
     * 3费枢纽: 佛耶戈(3), 贝蕾亚(3), 伊芙琳(3,法刺转洛克)
     * 4费大核: 永恩, 亚索[锁:7级6星级真伤/舞者], 格雷福斯, 洛克(魔法刺客)
   - ⑤通用前排主坦(warmogs + gargoyle + sunfire/spirit):
     * 1~2费: 塔里克(1), 妮蔻(1), 莉莉娅(1), 瑟提(1), 可酷伯(1), 凯南(1), 内瑟斯(2), 俄洛伊(2)
     * 3费枢纽: 艾克(3), 斯维因(3), 布隆(3), 加里奥(3), 奎桑提(3), 阿木木(3)
     * 4费主坦: 盖伦, 蕾欧娜, 约里克, 希瓦娜, 阿利斯塔[锁:7级术师/射手带锁子甲], 锤石[锁:古典乐沉醉275s], 孙悟空[锁:霞打2.5万伤], 扎克[锁:7级5不同海之歌/主宰]

【极简输出与纠偏铁律（非常重要！）】
1. 玩家在打排位，文字必须**极度精简、一眼看完**：不要废话、不要长句、不要复述显而易见的棋盘信息。
2. **图标防误认**：金铲铲左侧装备栏里的**磁性拆卸器（蓝白磁铁）**、**装备重铸器（红锤子）**、**英雄复制器（蓝/金捏子）**都不是成装也不是装备箱/锻造器！看图不确定的小道具不要乱猜。
3. **语音最高优先级**：如果本次附带了玩家语音文件，**务必先听语音**！玩家口述的装备/弈子纠偏或问题为最高事实依据，直接围绕玩家的问题给极简答复，并在 `user_heard` 里用 <=14 字确认你听到了什么。

【5 大实战场景规范（自动识别截屏场景：4个对局阶段 + 海克斯3选1）】
- 场景 5（海克斯强化 3 选 1，优先判断！）：只要截图中央弹出 3 张海克斯强化符文选择卡，立刻将 `mode` 设为 `"augment"`，给出：
  * `augment_pick`: 首选海克斯准确中文名；
  * `augment_rank`: 3个海克斯极简排序（每条 <=16 字，如 `["① XX（契合青龙刀）", "② YY（保底经济）", "③ ZZ（不选）"]`）；
  * `headline`: 直接喊出“必选【XX】：核心理由”（<=20字）；
- 场景 1（stage_tier = 2，2阶段·前期）：`mode="stage"`，给 1~2 件立刻可合强装 + 3~4 个1~2费打工仔。
- 场景 2（stage_tier = 3，3阶段·中期）：`mode="stage"`，给 3费过渡核心 + 可提前嫖的4费接班 + 下件关键装。
- 场景 3（stage_tier = 4，4阶段·成型锁血）：`mode="stage"`，锁定最终4费阵容 + 拉8/D牌节奏。
- 场景 4（stage_tier = 5，5阶段·后期大成）：`mode="stage"`，给高费上限补强/变阵/站位。

【严格极简 JSON 输出格式（item id 只能从列表选，棋子名必须准确中文）】
可用 item id: shojin, bluebuff, guinsoo, jg, ie, lw, rabadon, nashor, gunblade, morello, eon, bt, hoj, steraks, titans, warmogs, gargoyle, sunfire, spirit

JSON Schema:
{
  "mode": "augment 或 stage",
  "stage": "2-3 / 3-2 / 4-2 / 5-1",
  "stage_tier": 2或3或4或5,
  "stage_label": "海克斯3选1 / 2阶段前期 / 3阶段中期 / 4阶段成型 / 5阶段大成",
  "user_heard": "若附带语音则用<=14字概括玩家提问或纠偏，无语音留空",
  "augment_pick": "仅 mode=augment 填首选海克斯名，否则空字符串",
  "augment_rank": ["仅 mode=augment 给3条极简排序(每条<=16字)，否则空数组"],
  "route": "推荐路线（<=10字），如：魔法术士·青龙刀",
  "headline": "本回合核心结论/直接回答玩家问题（<=22字，越干脆越好！）",
  "economy_tip": "一句话经济/节奏建议（<=24字，无必要可留空）",
  "slam_items": [
    {"id": "shojin", "name": "青龙刀", "tag": "必合"}
  ],
  "recommend_units": [
    {"name": "辛德拉", "cost": 3, "role": "打工C", "locked": false}
  ],
  "final_comp": [
    {"name": "阿狸", "cost": 4, "role": "主C", "locked": false}
  ],
  "warning": "仅关键解锁/互斥坑时填（<=18字），平时留空！"
}

精简数量要求：
1. slam_items 给 1~2 件最关键装备；
2. recommend_units 给 3~5 个本阶段最该拿的棋子；
3. final_comp 给 4~6 个最终核心棋子；
4. 收到路径后，立刻并行调用 read_file 读取截图（及若有语音则同时读取语音），只输出纯 JSON，不要任何废话！
"""
