'use strict';

/* ------------------------------------------------------------------ */
/* Core helpers                                                        */
/* ------------------------------------------------------------------ */
const appEl = document.getElementById('app');
let state = { user: null, models: [], directory: [], dashboard: null };
let currentListing = null;
let routeSeq = 0;
let installPrompt = null;

const ESC_MAP = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };
function esc(v) { return String(v == null ? '' : v).replace(/[&<>"']/g, c => ESC_MAP[c]); }
function jsq(s) { return String(s == null ? '' : s).replace(/\\/g, '\\\\').replace(/'/g, "\\'").replace(/\n/g, '\\n'); }
function creatorName(l) {
  const name = String((l && l.owner_name) || '').trim();
  if (!name || /1[3-9]\d{9}/.test(name.replace(/[\s-]/g, ''))) return '未命名用户';
  return name;
}
function $(sel, root) { return (root || document).querySelector(sel); }
function $$(sel, root) { return Array.from((root || document).querySelectorAll(sel)); }
function toast(msg, ms) {
  const old = document.getElementById('toast-root');
  if (old) old.innerHTML = '';
  const el = document.createElement('div');
  el.className = 'toast';
  el.id = 'toast-root';
  el.textContent = msg;
  document.body.appendChild(el);
  setTimeout(() => { if (el.parentNode) el.remove(); }, ms || 2600);
}
async function api(path, opts) {
  const o = opts || {};
  const res = await fetch(path, o);
  let data = null;
  try { data = await res.json(); } catch (e) { data = null; }
  if (res.status === 401 && path === '/api/auth/login') {
    throw new Error((data && data.error) || '手机号或密码错误');
  }
  if (res.status === 401) {
    state.user = null;
    showLogin();
    throw new Error('unauth');
  }
  if (!res.ok) throw new Error((data && data.error) || ('请求失败（' + res.status + '）'));
  return data;
}
function jsonBody(method, body) {
  return { method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body || {}) };
}

/* ------------------------------------------------------------------ */
/* Formatting                                                          */
/* ------------------------------------------------------------------ */
const DIR_LABEL = { sell: '出售', buy: '采购' };
const STATUS_LABEL = { pending: '待确认', active: '有效', matching: '匹配中', locked: '已锁定', closed: '已关闭', expired: '已过期' };
const REBATE_LABEL = { buy: '买返', sell: '卖返', none: '无居间费', pending: '居间费待确认' };
const REBATE_PAYER = { buy: '买方承担', sell: '卖方承担', none: '无居间费', pending: '待确认' };
const LOC_LABEL = { domestic: '国内', overseas: '海外', pending: '交易地待确认' };
const REBATE_CLASS = { buy: 'b-buyback', sell: 'b-sellback', none: 'b-neutral', pending: 'b-neutral' };
const STATUS_CLASS = { pending: 'b-warn', active: 'b-ok', matching: 'b-blue', locked: 'b-amber', closed: 'b-neutral', expired: 'b-neutral' };

function amountChunks(n) {
  n = Number(n || 0);
  const abs = Math.abs(n);
  if (abs >= 1e8) return [String(Math.round(n / 1e8 * 100) / 100), '亿'];
  if (abs >= 1e4) return [(n / 1e4).toLocaleString('en-US', { maximumFractionDigits: 2 }), '万'];
  return [n.toLocaleString('en-US', { maximumFractionDigits: 2 }), ''];
}
function plainAmount(n) {
  const c = amountChunks(n);
  return c[0] + c[1];
}
function moneyText(parts) {
  if (!parts || !parts.length) return '—';
  return parts.map(c => (c.currency || '') + ' ' + plainAmount(c.amount)).join(' + ');
}
function amountHTML(parts, cls) {
  if (!parts || !parts.length) return '<span class="money-empty">待确认</span>';
  return parts.map((c, i) => {
    const cur = esc(c.currency || '');
    const ch = amountChunks(c.amount);
    const plus = i ? '<span class="plus">+</span>' : '';
    // The plus sign belongs to the amount after it, so a narrow card can wrap
    // "+ USDT 20万" as one unit instead of leaving "+" dangling at line end.
    return '<span class="money-part' + (i ? ' has-plus' : '') + '">' + plus + '<span class="cur' + (cur === 'USDT' ? ' usdt' : '') + '">' + cur + '</span>' + esc(ch[0]) + (ch[1] ? '<span class="unit">' + ch[1] + '</span>' : '') + '</span>';
  }).join('');
}
function qtyText(l) {
  let mn = l.quantity_min, mx = l.quantity_max, q = l.quantity;
  if (mn == null && mx == null) mn = mx = q;
  const unit = l.quantity_unit || '台';
  if (mn == null && mx == null) return '数量待确认';
  if (l.quantity_max == null && l.quantity == null && l.quantity_min != null) return String(Number(mn)) + ' ' + unit + '起订';
  if (Number(mn) === Number(mx)) return String(Number(mn)) + ' ' + unit;
  return String(Number(mn)) + '–' + String(Number(mx)) + ' ' + unit;
}
function rebateCapOf(l) {
  const a = (l && Array.isArray(l.rebate_cap_money)) ? l.rebate_cap_money : [];
  const x = a.find(c => Number(c && c.amount || 0) > 0);
  return x ? { currency: String(x.currency || '').toUpperCase(), amount: Number(x.amount) } : null;
}
function goodsTagsOf(l) {
  return (l && Array.isArray(l.goods_tags)) ? l.goods_tags.map(x => String(x == null ? '' : x).trim()).filter(Boolean) : [];
}
function goodsTagsHTML(l, cls) {
  return goodsTagsOf(l).map(t => '<span class="' + (cls || 'mini-tag goods-chip') + '">' + esc(t) + '</span>').join('');
}
function sumMoneyParts(groups) {
  const out = [], idx = {};
  (groups || []).forEach(group => (group || []).forEach(c => {
    if (!c) return;
    const cur = String(c.currency || '').trim().toUpperCase();
    const amt = Number(c.amount || 0);
    if (!cur || !Number.isFinite(amt) || amt === 0) return;
    if (cur in idx) out[idx[cur]].amount = Math.round((out[idx[cur]].amount + amt) * 100) / 100;
    else { idx[cur] = out.length; out.push({ currency: cur, amount: Math.round(amt * 100) / 100 }); }
  }));
  return out;
}
function moneySumText(groups) { const s = sumMoneyParts(groups); return s.length ? moneyText(s) : ''; }
function listingTotalMoney(l) {
  return sumMoneyParts([l.main_money || [], l.direction === 'sell' ? (l.commission_money || []) : []]);
}
function quoteTotalInfo(q) {
  const p = (q && q.pricing && typeof q.pricing === 'object') ? q.pricing : {};
  const main = Array.isArray(p.main_money) ? p.main_money : [];
  const lines = (p.show_commission === false) ? [] : (Array.isArray(p.lines) ? p.lines : []);
  const total = (Array.isArray(p.total_money) && p.total_money.length) ? p.total_money : sumMoneyParts([main, ...lines.map(x => x.money || [])]);
  const parts = [];
  const mainLabel = p.main_merged ? '主合同金额（已含卖价可返）' : (p.main_merged_extra || p.main_absorbed) ? '主合同金额（已含额外居间）' : '主合同金额';
  if (main.length) parts.push({ label: mainLabel, money: main });
  lines.forEach(x => parts.push({ label: x.label || '居间', money: x.money || [] }));
  const unit = p.quantity_unit || p.rebate_cap_unit || '';
  const unitBasis = (p.price_basis === 'unit' || p.extra_basis === 'unit' || !!p.rebate_cap_unit);
  return { total, parts, unit: unitBasis ? unit : '', totalText: total.length ? moneyText(total) : (q.formula_text || p.expression || ''), formulaText: q.formula_text || p.expression || '', hasPricing: !!p.price_mode };
}
function handshakeText(l) {
  if (!l.can_split) return '不同意握手单';
  if (!l.split_min) return '同意握手单（数量待补充）';
  return '同意握手单 ' + l.split_min + ' ' + (l.quantity_unit || '台');
}
function tradeLoc(l) {
  if (l.trade_location) return l.trade_location;
  if (l.trade_location_type === 'domestic') return '国内' + (l.trade_location_city ? ' · ' + l.trade_location_city : (l.trade_location_region ? ' · ' + l.trade_location_region : ''));
  if (l.trade_location_type === 'overseas') {
    const bits = ['海外'];
    if (l.trade_location_region) bits.push(l.trade_location_region);
    else if (l.trade_location_city) bits.push(l.trade_location_city);
    return bits.join(' · ');
  }
  return '交易地待确认';
}
function flowText(l) {
  const steps = l.flow_steps || [];
  if (!steps.length) return '未填写交易流程';
  return steps.map(s => typeof s === 'string' ? s : (s.title || '')).filter(Boolean).join(' → ');
}
function dirBadge(l) { return '<span class="badge ' + (l.direction === 'sell' ? 'b-sell' : 'b-buy') + '">' + (DIR_LABEL[l.direction] || l.direction) + '</span>'; }
function supplyInfo(l) {
  if (!l || l.direction !== 'sell') return null;
  const futures = l.supply_type === 'futures';
  return { type: futures ? 'futures' : 'spot', label: futures ? '期货' : '现货', cycle: futures ? String(l.supply_cycle || '').trim() : '' };
}
function supplyBadgeHTML(l, includeCycle = true) {
  const s = supplyInfo(l);
  if (!s) return '';
  const tip = s.type === 'futures' ? '期货供货' + (s.cycle ? ' · 供货周期：' + s.cycle : '') : '现货供货 · 已有货可安排交付';
  return '<span class="supply-chip ' + s.type + '" title="' + esc(tip) + '"><i class="supply-dot" aria-hidden="true"></i><span class="supply-kind">' + s.label + '</span>' +
    (includeCycle && s.cycle ? '<span class="supply-cycle">' + esc(s.cycle) + '</span>' : '') + '</span>';
}
function statusBadge(l) { return '<span class="badge ' + (STATUS_CLASS[l.status] || 'b-neutral') + '">' + esc(STATUS_LABEL[l.status] || l.status || '') + '</span>'; }
function statusPicker(l) {
  return '<span class="status-picker ' + (STATUS_CLASS[l.status] || 'b-neutral') + '">' +
    '<span class="status-picker-label">状态</span><b class="status-picker-value">' + esc(STATUS_LABEL[l.status] || l.status || '') + '</b>' + icon('chevronDown', 15) +
    '<select id="statusSelect" aria-label="更改状态" onchange="changeStatus(' + l.id + ',this.value)">' + Object.keys(STATUS_LABEL).map(k => '<option value="' + k + '"' + (l.status === k ? ' selected' : '') + '>' + esc(STATUS_LABEL[k]) + '</option>').join('') + '</select>' +
    '</span>';
}
function rebateBadge(l, prominent = false) {
  if (!l.rebate_side || l.rebate_side === 'pending') return '';
  if (prominent) {
    const label = REBATE_LABEL[l.rebate_side] || l.rebate_side;
    const sub = l.rebate_side === 'buy' ? '买方承担' : l.rebate_side === 'sell' ? '卖方承担' : '';
    return '<span class="rebate-flag ' + (REBATE_CLASS[l.rebate_side] || 'b-neutral') + '"><span class="rebate-flag-main">' + esc(label) + '</span>' + (sub ? '<span class="rebate-flag-sub">' + esc(sub) + '</span>' : '') + '</span>';
  }
  return '<span class="badge ' + (REBATE_CLASS[l.rebate_side] || 'b-neutral') + '">' + (REBATE_LABEL[l.rebate_side] || l.rebate_side) + '</span>';
}
function timeShort(s) { return esc((s || '').slice(5, 16)); }
function modelTitle(l) { return l.title || [l.brand, l.gpu_model, l.spec].filter(Boolean).join(' ') || '待确认型号'; }
function commissionText(list) {
  if (!list || !list.length) return '—';
  return list.map(x => x.currency + ' ' + plainAmount(x.amount)).join(' + ');
}
function allCurrencies(l) {
  const out = new Set();
  ['main_money', 'commission_money', 'cap_money'].forEach(f => (l[f] || []).forEach(c => out.add(c.currency)));
  return Array.from(out);
}

function cxLabel(value) {
  return value === 'CX7' ? 'CX7' : value === 'CX8' ? 'CX8' : value === 'N/A' ? '不适用' : '待确认';
}
function cxBadgeHTML(l) {
  const v = l && l.cx_version;
  if (!v) return '';
  return '<span class="cx-chip' + (v === 'N/A' ? ' na' : '') + '">' + esc(cxLabel(v)) + '</span>';
}
function tradeDateParts(iso) {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(iso || '');
  if (!m) return null;
  const y = Number(m[1]), mo = Number(m[2]), d = Number(m[3]);
  const dt = new Date(iso + 'T00:00:00');
  if (isNaN(dt) || dt.getFullYear() !== y || dt.getMonth() !== mo - 1 || dt.getDate() !== d) return null;
  return { year: m[1], month: mo, day: d, md: mo + '月' + d + '日', weekday: ['周日', '周一', '周二', '周三', '周四', '周五', '周六'][dt.getDay()] };
}
function tradeDateSummary(l) {
  const dates = Array.isArray(l.trade_dates) ? l.trade_dates : [];
  if (dates.length > 1) return dates.length + ' 个可交易日';
  if (dates.length === 1) {
    const p = tradeDateParts(dates[0]);
    return (p ? p.md : dates[0]) + ' 可交易';
  }
  return l.trade_time || '';
}
function scheduleHTML(l) {
  const dates = Array.isArray(l.trade_dates) ? l.trade_dates.filter(x => tradeDateParts(x)) : [];
  const note = (l.trade_time || '').trim();
  if (!dates.length && !note) return '';
  if (dates.length) {
    const tiles = dates.map(iso => {
      const p = tradeDateParts(iso);
      return '<div class="schedule-date" data-date="' + esc(iso) + '"><span class="sd-year">' + esc(p.year) + '</span><b>' + esc(p.md) + '</b><span class="sd-weekday">' + esc(p.weekday) + '</span></div>';
    }).join('');
    return '<div class="schedule-block"><div class="schedule-head"><span class="schedule-title">到货 / 可交易日期</span>' + (dates.length > 1 ? '<span class="schedule-count">共 ' + dates.length + ' 个日期</span>' : '') + '</div><div class="schedule-dates">' + tiles + '</div>' + (note ? '<div class="schedule-note">其他时间说明：' + esc(note) + '</div>' : '') + '</div>';
  }
  return '<div class="schedule-block"><div class="schedule-head"><span class="schedule-title">可交易时间</span></div><div class="schedule-note-text">' + esc(note) + '</div></div>';
}
function saleNotesOf(l) {
  if (!l || l.direction !== 'sell' || !Array.isArray(l.sale_notes)) return [];
  return l.sale_notes.map(x => String(x == null ? '' : x).trim()).filter(Boolean);
}
function saleNotesHTML(l) {
  const notes = saleNotesOf(l);
  if (!notes.length) return '';
  return '<section class="sale-notes" id="saleNotes"><div class="sale-notes-head"><span class="sale-notes-badge">卖方特别备注</span><span class="sale-notes-en">SELLER NOTES</span><span class="sale-notes-count">' + notes.length + ' 条</span></div><div class="sale-notes-list">' + notes.map(n => '<div class="sale-note"><i></i><span>' + esc(n) + '</span></div>').join('') + '</div></section>';
}
const CONFIG_CATEGORIES = ['整机平台', 'GPU 基板', '处理器', '内存', 'NVMe SSD', 'M.2 SSD', 'DPU', '网络', '质保服务', '支持服务', '装配费', '线缆', '风罩配件', '其他硬件'];
function configRowHTML(item) {
  const x = item || {};
  return '<div class="config-edit-row">' +
    '<input class="cfg-input cfg-cat" data-cfg="category" list="cfgCategoryList" value="' + esc(x.category || '') + '" placeholder="类别">' +
    '<input class="cfg-input cfg-part" data-cfg="part_no" value="' + esc(x.part_no || '') + '" placeholder="SMC 料号 / Product ID">' +
    '<textarea class="cfg-input cfg-desc" data-cfg="description" rows="2" placeholder="物料描述">' + esc(x.description || '') + '</textarea>' +
    '<input class="cfg-input cfg-qty" data-cfg="qty" type="number" min="0" step="any" value="' + esc(x.qty == null ? '' : x.qty) + '" placeholder="数量">' +
    '<button type="button" class="cfg-remove" title="删除本行" onclick="removeConfigRow(this)">×</button>' +
  '</div>';
}
function configSheetEditHTML(cfg) {
  const c = cfg && typeof cfg === 'object' ? cfg : {};
  const items = Array.isArray(c.items) ? c.items : [];
  const catOptions = CONFIG_CATEGORIES.slice();
  items.forEach(x => { if (x && x.category && !catOptions.includes(x.category)) catOptions.push(x.category); });
  const highlights = Array.isArray(c.highlights) ? c.highlights : [];
  const notes = Array.isArray(c.notes) ? c.notes : [];
  return '<datalist id="cfgCategoryList">' + catOptions.map(x => '<option value="' + esc(x) + '"></option>').join('') + '</datalist>' +
    '<div class="config-edit-meta"><div><label>配置单标题</label><input id="cfg-title" value="' + esc(c.title || '') + '" placeholder="如：Supermicro SYS-822GS-NB3RT 服务器配置单"></div>' +
    '<div><label>副标题 / 说明</label><input id="cfg-subtitle" value="' + esc(c.subtitle || '') + '" placeholder="如：8U HGX B300 8卡 · 单台配置"></div></div>' +
    '<div class="config-edit-cols"><span>类别</span><span>SMC 料号 / Product ID</span><span>物料描述</span><span>数量 / 台</span><span></span></div>' +
    '<div id="cfgRows">' + (items.length ? items.map(configRowHTML).join('') : '<div class="config-edit-empty" id="cfgEmpty">暂无配置行：可上传图片识别，或点击「手动添加一行」。</div>') + '</div>' +
    '<div class="config-edit-tools"><button type="button" class="btn btn-sm" onclick="addConfigRow()">' + icon('plus', 12) + ' 手动添加一行</button><span>识别结果就是初稿：请逐项核对并修改料号、描述和数量后，再点击页面底部保存发布。</span></div>' +
    '<div class="config-edit-meta" style="margin-top:7px"><div><label>配置摘要（逗号分隔，可留空）</label><input id="cfg-highlights" value="' + esc(highlights.join('，')) + '" placeholder="如：8U 8卡 HGX B300，32×128GB DDR5"></div>' +
    '<div><label>配置备注（每行一条，可留空）</label><textarea id="cfg-notes" rows="2">' + esc(notes.join('\n')) + '</textarea></div></div>';
}
function addConfigRow() {
  const box = document.getElementById('cfgRows'); if (!box) return;
  const empty = document.getElementById('cfgEmpty'); if (empty) empty.remove();
  box.insertAdjacentHTML('beforeend', configRowHTML({}));
  const rows = box.querySelectorAll('.config-edit-row'); const last = rows[rows.length - 1];
  if (last) { const input = last.querySelector('.cfg-cat'); if (input) input.focus(); }
}
function removeConfigRow(btn) {
  const row = btn && btn.closest('.config-edit-row'); if (row) row.remove();
  const box = document.getElementById('cfgRows'); if (box && !box.querySelector('.config-edit-row') && !document.getElementById('cfgEmpty')) box.insertAdjacentHTML('beforeend', '<div class="config-edit-empty" id="cfgEmpty">暂无配置行：可上传图片识别，或点击「手动添加一行」。</div>');
}
function readConfigSheetFromForm() {
  const box = document.getElementById('configEditor'); if (!box) return {};
  const gv = id => { const e = document.getElementById(id); return e ? e.value : ''; };
  const items = Array.from(box.querySelectorAll('.config-edit-row')).map(row => {
    const get = name => { const e = row.querySelector('[data-cfg="' + name + '"]'); return e ? e.value.trim() : ''; };
    const qtyRaw = get('qty');
    return { category: get('category') || '其他硬件', part_no: get('part_no'), description: get('description'), qty: qtyRaw === '' ? null : Number(qtyRaw) };
  }).filter(x => x.part_no || x.description || x.category && (x.part_no || x.description));
  if (!items.length) return {};
  const old = (intakeState.parsed && intakeState.parsed.config_sheet) || {};
  const splitList = (s, re) => String(s || '').split(re).map(x => x.trim()).filter(Boolean);
  return {
    title: gv('cfg-title') || '服务器配置单', subtitle: gv('cfg-subtitle'), scope: old.scope || '单台核心配置',
    source: old.source || (intakeState.configFile ? '配置单图片自动识别（发布前人工核对）' : '人工填写'),
    source_item_count: old.source_item_count || items.length,
    highlights: splitList(gv('cfg-highlights'), /[,，、\n]+/), notes: splitList(gv('cfg-notes'), /\n+/),
    items: items.map((x, i) => ({ ...x, seq: i + 1 })), other_items: old.other_items || [],
  };
}
async function recognizeConfigImage(file) {
  if (!file) return;
  if (!/^image\/(jpeg|png|webp|bmp)$/.test(file.type || '')) { toast('请选择 JPG / PNG / WEBP / BMP 配置单图片'); return; }
  if (file.size > 10 * 1024 * 1024) { toast('配置单图片不能超过 10MB'); return; }
  const status = document.getElementById('configOcrStatus');
  if (status) status.textContent = '正在自动识别配置单，请稍候…';
  try {
    const fd = new FormData(); fd.append('image', file);
    const r = await api('/api/config-sheet/recognize', { method: 'POST', body: fd });
    intakeState.configFile = file;
    intakeState.parsed = intakeState.parsed || {};
    intakeState.parsed.config_sheet = r.config_sheet || {};
    const ed = document.getElementById('configEditor'); if (ed) ed.innerHTML = configSheetEditHTML(r.config_sheet || {});
    if (status) status.innerHTML = '<b>识别完成：' + Number(r.recognized_rows || 0) + ' 行配置</b>（核心硬件 ' + Number(r.hardware_rows != null ? r.hardware_rows : (r.core_rows || 0)) + ' 项；服务/配件行也已全部列入下方）。请逐项核对并修改后发布；原始图片将在保存时作为附件上传。' + ((r.warnings || []).length ? '<span class="cfg-warn">' + esc(r.warnings.join(' ')) + '</span>' : '');
    toast('配置单识别完成，请逐项核对');
  } catch (e) {
    if (e.message !== 'unauth') { toast(e.message); if (status) status.textContent = '识别失败：' + e.message; }
  }
}
function normalizeDateInputToken(raw) {
  const s = String(raw || '').trim();
  const m = /^(\d{4})[-\/.](\d{1,2})[-\/.](\d{1,2})$/.exec(s) || /^(\d{4})年(\d{1,2})月(\d{1,2})日$/.exec(s);
  if (!m) return '';
  const y = Number(m[1]), mo = Number(m[2]), d = Number(m[3]);
  const iso = String(y).padStart(4, '0') + '-' + String(mo).padStart(2, '0') + '-' + String(d).padStart(2, '0');
  return tradeDateParts(iso) ? iso : '';
}
function parseTradeDateInput(text) {
  const tokens = String(text || '').split(/[，,、;；\n]+/).map(x => x.trim()).filter(Boolean);
  const dates = [];
  for (const token of tokens) {
    const iso = normalizeDateInputToken(token);
    if (!iso) return { error: token, dates: [] };
    if (!dates.includes(iso)) dates.push(iso);
  }
  dates.sort();
  return { dates, error: '' };
}

/* ------------------------------------------------------------------ */
/* Shell / navigation                                                  */
/* ------------------------------------------------------------------ */
const NAV_ITEMS = [
  ['listings', '#/listings', 'listings', '供需盘'],
  ['intake', '#/intake', 'intake', '智能录入'],
  ['matches', '#/matches', 'matches', '智能匹配'],
  ['files', '#/files', 'files', '文件库'],
  ['models', '#/models', 'models', 'GPU 型号库'],
  ['about', '#/about', 'about', '关于与开发者'],
];

function sidebarHTML(active) {
  const u = state.user || {};
  const d = state.dashboard || {};
  const cnt = (id) => {
    if (id === 'listings' && d.total != null) return '<span class="cnt">' + d.total + '</span>';
    if (id === 'matches' && d.pending_matches != null) return '<span class="cnt">' + d.pending_matches + '</span>';
    if (id === 'deletions' && d.pending_deletions != null) return '<span class="cnt">' + d.pending_deletions + '</span>';
    return '';
  };
  const role = { superadmin: '超级管理员', admin: '管理员', manager: '主管', sales: '业务员', finance: '财务' }[u.role] || u.role || '成员';
  const navItems = NAV_ITEMS.slice();
  if ((state.user || {}).role === 'superadmin') navItems.splice(navItems.length - 1, 0, ['accounts', '#/accounts', 'accounts', '账号管理']);
  if (['superadmin', 'admin'].includes((state.user || {}).role)) navItems.splice(navItems.length - 1, 0, ['deletions', '#/deletions', 'trash', '删除管理']);
  if (['superadmin', 'admin'].includes((state.user || {}).role)) navItems.splice(navItems.length - 1, 0, ['shareTraces', '#/share-traces', 'share', '分享追溯']);
  const nav = navItems.map(([id, href, ico, label]) =>
    '<a class="nav-item' + (active === id ? ' active' : '') + '" href="' + href + '"><span class="ni">' + icon(ico, 18) + '</span><span>' + label + '</span>' + cnt(id) + '</a>'
  ).join('');
  return '<aside class="sidebar">' +
    '<div class="brandline"><div class="brand-lockup"><div class="brand-mark">B</div><div class="brand-copy"><div class="brand-word">BidMart</div><div class="brand-sub">GPU 算力供需工作台</div></div></div></div>' +
    '<div class="nav-caption">工作台</div>' + nav +
    '<div class="sidebar-grow"></div>' +
    '<div class="sidebar-note"><b>多币种 · 多型号</b>支持 B300 / GB300 / H200 / 5090 涡轮卡 / PRO 6000，可随时新增。</div>' +
    '<div class="user-block">' +
      '<div class="user-head"><div class="avatar">' + esc((u.display_name || u.username || 'U').slice(0, 1).toUpperCase()) + '</div><div class="user-meta"><div class="un">' + esc(u.display_name || u.username) + '</div><div class="ur">' + role + ' · BidMart</div></div></div>' +
      '<div class="user-actions"><button class="user-action-btn" onclick="openChangePassword()">' + icon('shield', 14) + '<span>修改密码</span></button><button class="user-action-btn logout" onclick="doLogout()">' + icon('logout', 14) + '<span>退出登录</span></button></div>' +
    '</div>' +
    '</aside>';
}

function bottomNavHTML(active) {
  const items = [['listings', '#/listings', 'listings', '盘面'], ['matches', '#/matches', 'matches', '匹配'], ['intake', '#/intake', 'intake', '录入'], ['models', '#/models', 'models', '型号'], ['about', '#/about', 'more', '更多']];
  return '<nav class="bottom-nav">' + items.map(([id, href, ico, label]) =>
    '<a class="' + (active === id ? 'active ' : '') + (id === 'intake' ? 'entry' : '') + '" href="' + href + '"><span class="bn-ico">' + icon(ico, 22) + '</span><span>' + label + '</span></a>'
  ).join('') + '</nav>';
}

function renderShell(active, crumb, content) {
  appEl.innerHTML = '<div class="app-shell">' + sidebarHTML(active) +
    '<div class="main"><header class="topbar"><div class="topbar-title"><div class="crumb">' + crumb + '</div><span class="crumb-en" aria-hidden="true">GPU Computing Server-BidMart</span></div>' +
    '<form class="top-search" id="topSearchForm"><span class="top-search-ico">' + icon('search', 16) + '</span><input id="topSearchInput" placeholder="搜索编号、型号、品牌、原文…" autocomplete="off"></form>' +
    '<a class="top-icon" href="#/about" title="关于与开发者">' + icon('info', 17) + '</a></header>' +
    '<div class="page" id="page">' + (content || '') + '</div></div></div>' + bottomNavHTML(active) +
    '<div id="modal-root"></div>';
  const sf = document.getElementById('topSearchForm');
  if (sf) sf.addEventListener('submit', e => {
    e.preventDefault();
    const v = (document.getElementById('topSearchInput').value || '').trim();
    location.hash = '#/listings' + (v ? '?q=' + encodeURIComponent(v) : '');
  });
}

async function loadModels() {
  try { const r = await api('/api/models'); state.models = r.items || []; } catch (e) { state.models = []; }
}
async function loadDirectory() {
  try { const r = await api('/api/directory/users'); state.directory = r.items || []; } catch (e) { state.directory = []; }
}

function doLogout() {
  fetch('/api/auth/logout', { method: 'POST' }).finally(() => { state.user = null; state.dashboard = null; location.hash = '#/login'; showLogin(); });
}

function openChangePassword() {
  if (!state.user) return;
  const u = state.user;
  openModal('<button class="modal-close" onclick="closeModal()" aria-label="关闭">' + icon('x', 18) + '</button>' +
    '<h3>修改登录密码</h3><div class="ms">当前账号：' + esc(u.display_name || u.username || '') + ' · ' + esc(u.phone || u.username || '') + '。修改后下次登录请使用新密码。</div>' +
    '<div class="pw-form">' +
      '<div><label>当前密码 *</label><input id="pw-current" type="password" autocomplete="current-password" placeholder="请输入当前登录密码"></div>' +
      '<div><label>新密码 *</label><input id="pw-new" type="password" autocomplete="new-password" maxlength="128" placeholder="至少 8 位，不能与当前密码相同"></div>' +
      '<div><label>确认新密码 *</label><input id="pw-confirm" type="password" autocomplete="new-password" maxlength="128" placeholder="再次输入新密码"></div>' +
      '<div class="input-tip">新密码至少 8 位、最多 128 位。修改成功后当前设备保持登录；其他设备仍保持各自会话，如需退出请分别退出登录。</div>' +
    '</div>' +
    '<div class="modal-actions"><button class="btn" onclick="closeModal()">取消</button><button class="btn btn-lime" id="pw-submit" onclick="submitChangePassword()">确认修改密码</button></div>');
  const first = document.getElementById('pw-current'); if (first) setTimeout(() => first.focus(), 40);
}
async function submitChangePassword() {
  const cur = (document.getElementById('pw-current') || {}).value || '';
  const nw = (document.getElementById('pw-new') || {}).value || '';
  const cf = (document.getElementById('pw-confirm') || {}).value || '';
  if (!cur) { toast('请输入当前密码'); return; }
  if (nw.length < 8) { toast('新密码至少 8 位'); return; }
  if (nw.length > 128) { toast('新密码不能超过 128 位'); return; }
  if (nw !== cf) { toast('两次输入的新密码不一致'); return; }
  if (nw === cur) { toast('新密码不能与当前密码相同'); return; }
  const btn = document.getElementById('pw-submit'); if (btn) btn.disabled = true;
  try {
    const r = await api('/api/auth/change-password', jsonBody('POST', { current_password: cur, new_password: nw, confirm_password: cf }));
    closeModal(); toast(r.message || '登录密码已修改，下次登录请使用新密码');
  } catch (e) { if (e.message !== 'unauth') toast(e.message); if (btn) btn.disabled = false; }
}

window.addEventListener('hashchange', () => route());

/* ------------------------------------------------------------------ */
/* Login                                                               */
/* ------------------------------------------------------------------ */
function showLogin() {
  routeSeq++;
  appEl.innerHTML = '<div class="qp-login">' +
    '<section class="qp-paper">' +
    '<img class="qp-paper-img" src="/static/login-quiet-paper.jpg" alt="">' +
    '<div class="qp-paper-brand">BidMart</div>' +
  '<div class="qp-paper-meta">WEB DESK · V0.1.0 Community</div>' +
    '<div class="qp-paper-note">原文留痕 · 人工确认 · 云端同步</div>' +
    '</section>' +
    '<section class="qp-entry"><div class="qp-entry-inner">' +
    '<div class="qp-kicker">GPU SUPPLY &amp; DEMAND</div>' +
    '<h1 class="qp-title">算力供需<br>清清楚楚</h1>' +
    '<p class="qp-lede">把一条消息，做成一张有据可依的供需单。</p>' +
    '<form id="loginForm" class="qp-form">' +
    '<div class="qp-field"><label for="loginUser">手机号</label><input id="loginUser" name="phone" type="tel" inputmode="numeric" autocomplete="tel" maxlength="11" placeholder="请输入手机号" required></div>' +
    '<div class="qp-field"><label for="loginPass">密码</label><input id="loginPass" name="password" type="password" autocomplete="current-password" placeholder="请输入密码" required><button type="button" id="loginEye" class="qp-eye" aria-label="显示或隐藏密码">显示</button></div>' +
    '<button class="qp-submit" type="submit"><span>进入工作台</span><b>' + icon('arrowRight', 24) + '</b></button><div class="login-error qp-error" id="loginError"></div></form>' +
  '<div class="qp-foot"><span>同一账号 · 同一份云端数据</span><span>Byang · BidMart v0.1.0-community · Web</span></div>' +
  '<div class="qp-app-get"><span>社区版</span><span>Android 源码随仓库提供</span></div>' +
    '</div></section></div>';
  const eye = document.getElementById('loginEye');
  eye.addEventListener('click', () => {
    const p = document.getElementById('loginPass');
    p.type = p.type === 'password' ? 'text' : 'password';
    eye.textContent = p.type === 'password' ? '显示' : '隐藏';
    p.focus();
  });
  const f = document.getElementById('loginForm');
  f.addEventListener('submit', async e => {
    e.preventDefault();
    const b = document.getElementById('loginError');
    b.textContent = '';
    const btn = f.querySelector('button[type=submit]');
    btn.disabled = true;
    try {
      const r = await api('/api/auth/login', jsonBody('POST', { phone: document.getElementById('loginUser').value.replace(/[\s-]/g, ''), password: document.getElementById('loginPass').value }));
      state.user = r.user;
      await loadModels();
      if (!location.hash || location.hash === '#/login') history.replaceState(null, '', '#/listings');
      await route();
    } catch (err) {
      b.textContent = err.message === 'unauth' ? '' : err.message;
    } finally { btn.disabled = false; }
  });
  setTimeout(() => { const u = document.getElementById('loginUser'); if (u) u.focus(); }, 50);
}

/* ------------------------------------------------------------------ */
/* Listing page                                                        */
/* ------------------------------------------------------------------ */
function _listParams() {
  const h = location.hash.slice(1) || '';
  const i = h.indexOf('?');
  return new URLSearchParams(i >= 0 ? h.slice(i + 1) : '');
}
function _setListHash(p) { location.hash = '#/listings' + (p.toString() ? '?' + p.toString() : ''); }
function setListParam(k, v) { const p = _listParams(); if (v === '' || v == null) p.delete(k); else p.set(k, v); _setListHash(p); }
function toggleListParam(k, v) {
  const p = _listParams(); const arr = (p.get(k) || '').split(',').filter(Boolean); const i = arr.indexOf(v);
  if (i >= 0) arr.splice(i, 1); else arr.push(v);
  if (arr.length) p.set(k, arr.join(',')); else p.delete(k);
  _setListHash(p);
}
function applyListSearch() {
  const el = document.getElementById('listSearch'); if (!el) return;
  setListParam('q', el.value.trim());
}

function listingCardHTML(l) {
  const combo = (l.main_money || []).length > 1;
  const keyRecommended = !!l.is_featured;
  const sched = tradeDateSummary(l);
  const notes = saleNotesOf(l);
  const flowSteps = (l.flow_steps || []).map(s => typeof s === 'string' ? s : (s.title || '')).filter(Boolean);
  const tags = [];
  if (combo) tags.push('<span class="badge b-warn">组合付款</span>');
  if (notes.length) tags.push('<span class="sale-note-chip">卖方备注 ' + notes.length + '</span>');
  if (flowSteps.length) tags.push('<span class="mini-tag flow-count" title="' + esc(flowSteps.join(' → ')) + '">流程 ' + flowSteps.length + ' 步</span>');
  goodsTagsOf(l).forEach(t => tags.push('<span class="mini-tag goods-chip">' + esc(t) + '</span>'));
  tags.push('<span class="mini-tag">' + esc(tradeLoc(l)) + '</span>');
  if (sched) tags.push('<span class="mini-tag lime">' + esc(sched) + '</span>');
  if (l.direction === 'buy') {
    tags.push('<span class="mini-tag">' + esc(handshakeText(l)) + '</span>');
  } else {
    if (l.can_split && l.split_min) tags.push('<span class="mini-tag">可拆 ' + esc(l.split_min) + ' ' + esc(l.quantity_unit || '台') + '</span>');
    if (!sched && l.can_split === false) tags.push('<span class="mini-tag">' + esc(qtyText(l)) + '</span>');
  }
  const isSell = l.direction === 'sell';
  const totalMoney = listingTotalMoney(l);
  const cardMoney = totalMoney.length ? totalMoney : (l.main_money || []);
  const cardUnit = l.quantity_unit || '台';
  const cap = isSell ? rebateCapOf(l) : null;
  const sub = [];
  if (isSell) {
    const mainPart = (l.main_money || []).length ? ('主合同 ' + esc(moneyText(l.main_money)) + (l.price_basis === 'unit' ? '/' + esc(cardUnit) : '')) : '';
    const commPart = (l.commission_money || []).filter(x => Number(x && x.amount || 0) !== 0);
    const pieces = [mainPart];
    if (commPart.length) pieces.push('原单居间 ' + esc(moneyText(commPart)) + (l.price_basis === 'unit' ? '/' + esc(cardUnit) : ''));
    if (pieces.filter(Boolean).length) sub.push(pieces.filter(Boolean).join(' + '));
    if (cap) sub.push('卖价可返上限 ' + esc(moneyText([cap])) + '/' + esc(l.quantity_unit || '套'));
    if ((l.cap_money || []).length) sub.push('上限价 ' + esc(moneyText(l.cap_money)));
  } else {
    if ((l.cap_money || []).length) sub.push('最高可接受价 ' + esc(moneyText(l.cap_money)));
  }
  const subline = sub.length ? sub.join(' · ') : '报价口径待确认';
  const cardMoneyLabel = isSell ? (l.direction === 'sell' ? '对外总金额' + (l.price_basis === 'unit' ? '（每' + cardUnit + '）' : '') : '') : '目标采购价';
  return '<a class="listing-card' + (l.match_count > 0 && l.direction === 'sell' ? ' featured' : '') + (keyRecommended ? ' key-recommended' : '') + '" href="#/listing/' + l.id + '">' +
    '<div class="card-top">' + dirBadge(l) + (l.direction === 'sell' ? supplyBadgeHTML(l) : '') + '<span class="id-code">' + esc(l.code) + '</span>' + statusBadge(l) +
    (l.match_count > 0 ? '<span class="badge b-blue">匹配推荐</span>' : '') + '<span class="spacer"></span>' + (keyRecommended ? '<span class="key-rec-badge">★ 重点推荐</span>' : '') + '</div>' +
    '<h3 class="card-title">' + esc(l.title || [l.brand, l.gpu_model, l.spec].filter(Boolean).join(' ') || '待确认型号') + '</h3>' +
    '<div class="card-spec-row"><span class="spec-model">' + esc(l.gpu_model || '待确认型号') + (l.spec ? ' ' + esc(l.spec) : '') + '</span>' + cxBadgeHTML(l) + '</div>' +
    '<div class="card-qty">' + esc(qtyText(l)) + (l.gpu_category ? '　·　' + esc(l.gpu_category) : '') + '</div>' +
    '<div class="card-price-row"><div><div class="card-total-label">' + esc(cardMoneyLabel) + '</div><div class="big-money">' + amountHTML(cardMoney) + '</div><div class="price-sub">' + subline + '</div></div>' +
    '<div class="price-side">' + rebateBadge(l, true) + '</div></div>' +
    '<div class="tagrow">' + tags.join('') + '</div>' +
    '<div class="card-foot"><span class="party"><i></i>' + esc(creatorName(l)) + '</span><span class="spacer"></span>' +
    (l.match_count > 0 ? '<span class="matchpill">匹配 ' + l.match_count + ' 条</span>' : '') +
    '<span>' + timeShort(l.updated_at || l.created_at) + '</span></div></a>';
}

async function showListings(params) {
  const seq = ++routeSeq;
  renderShell('listings', '<b>供需盘</b>', '<div class="loading">正在加载供需盘…</div>');
  const topInp = document.getElementById('topSearchInput');
  if (topInp && params.get('q')) topInp.value = params.get('q');
  let d, res;
  try {
    [d, res] = await Promise.all([api('/api/dashboard'), api('/api/listings?' + params.toString())]);
  } catch (e) {
    if (e.message !== 'unauth' && seq === routeSeq) document.getElementById('page').innerHTML = '<div class="empty-state"><b>加载失败</b>' + esc(e.message) + '</div>';
    return;
  }
  if (seq !== routeSeq) return;
  state.dashboard = d;
  const q = params.get('q') || '';
  const dir = params.get('direction') || '';
  const models = state.models.filter(m => m.active !== 0 && m.active !== false);
  const selModels = (params.get('model') || '').split(',').filter(Boolean);
  const selCur = (params.get('currency') || '').split(',').filter(Boolean);
  const combo = params.get('combo') === '1';
  const loc = params.get('location') || '';
  const reb = params.get('rebate') || '';
  const sort = params.get('sort') || 'smart';

  const modelChips = models.slice(0, 6).map(m => '<button class="chip-btn' + (selModels.includes(m.name) ? ' on lime' : '') + '" onclick="toggleListParam(\'model\',\'' + jsq(m.name) + '\')">' + esc(m.name) + '</button>').join('');
  const curChips = ['CNY', 'HKD', 'USD', 'USDT'].map(c => '<button class="chip-btn' + (selCur.includes(c) ? ' on' : '') + '" onclick="toggleListParam(\'currency\',\'' + c + '\')">' + c + '</button>').join('');
  const resultWord = res.items.length ? '' : '<div class="empty-state"><b>没有符合条件的供需单</b>试试减少筛选条件，或新录入一条。</div>';
  const html = '<div class="page-head"><div><h1>供需盘</h1><p>采购与出售统一管理，型号覆盖 B300 / GB300 / H200 / 5090 涡轮卡 / PRO 6000 等；支持多币种组合付款与自由填写交易地。</p></div>' +
    '<div class="page-actions listings-actions"><a class="btn" href="/api/listings/export.csv">' + icon('download', 14) + ' 导出列表</a><a class="btn btn-dark" href="#/intake">' + icon('sparkles', 14) + ' 智能录入</a></div></div>' +
    '<div class="stats-grid">' +
    '<div class="stat-card"><div class="sl">今日新增</div><div class="sv">' + d.today_new + ' <small>条</small></div><div class="sd">待确认 ' + d.pending_review + ' 条</div></div>' +
    '<div class="stat-card"><div class="sl">有效供需</div><div class="sv">' + res.facets.all + ' <small>条</small></div><div class="sd">出售 ' + res.facets.sell + ' · 采购 ' + res.facets.buy + '</div></div>' +
    '<div class="stat-card"><div class="sl">待匹配</div><div class="sv">' + d.pending_matches + ' <small>组</small></div><div class="sd">高匹配（≥85 分）' + d.matches_high + ' 组</div></div></div>' +
    '<div class="filter-box" id="filters"><div class="filter-top"><div class="seg">' +
    '<button class="' + (!dir ? 'active' : '') + '" onclick="setListParam(\'direction\',\'\')">全部 <span>' + res.facets.all + '</span></button>' +
    '<button class="' + (dir === 'sell' ? 'active' : '') + '" onclick="setListParam(\'direction\',\'sell\')">出售 <span>' + res.facets.sell + '</span></button>' +
    '<button class="' + (dir === 'buy' ? 'active' : '') + '" onclick="setListParam(\'direction\',\'buy\')">采购 <span>' + res.facets.buy + '</span></button></div>' +
    '<div class="filter-actions"><a class="chip-btn dashed" href="#/models">' + icon('listings', 12) + ' ' + ((state.user || {}).role === 'superadmin' ? '管理型号' : '查看型号') + '</a><button class="filter-reset" onclick="location.hash=\'#/listings\'">' + icon('rotateCcw', 13) + ' 清空筛选</button></div></div>' +
    '<div class="filter-main">' +
      '<div class="filter-group"><span class="filter-label">型号</span><div class="filter-options">' + modelChips + '</div></div>' +
      '<div class="filter-group"><span class="filter-label">币种</span><div class="filter-options">' + curChips + '<button class="chip-btn' + (combo ? ' on' : '') + '" onclick="setListParam(\'combo\',\'' + (combo ? '' : '1') + '\')">组合付款</button></div></div>' +
      '<div class="filter-group"><span class="filter-label">居间费</span><div class="filter-options">' +
        '<button class="chip-btn' + (reb === 'buy' ? ' on' : '') + '" onclick="setListParam(\'rebate\',\'' + (reb === 'buy' ? '' : 'buy') + '\')">买返</button>' +
        '<button class="chip-btn' + (reb === 'sell' ? ' on' : '') + '" onclick="setListParam(\'rebate\',\'' + (reb === 'sell' ? '' : 'sell') + '\')">卖返</button></div></div>' +
      '<div class="filter-group"><span class="filter-label">状态</span><div class="filter-options">' +
        '<button class="chip-btn' + (params.get('status') === 'pending' ? ' on' : '') + '" onclick="setListParam(\'status\',\'' + (params.get('status') === 'pending' ? '' : 'pending') + '\')">待确认</button>' +
        '<button class="chip-btn' + (params.get('status') === 'active' ? ' on' : '') + '" onclick="setListParam(\'status\',\'' + (params.get('status') === 'active' ? '' : 'active') + '\')">有效</button></div></div>' +
    '</div>' +
    '<div class="filter-bottom"><div class="filter-search"><span class="filter-search-ico">' + icon('search', 15) + '</span><input id="listSearch" placeholder="搜索编号、型号、品牌、原文…" value="' + esc(q) + '" onkeydown="if(event.key===\'Enter\'){event.preventDefault();applyListSearch();}"><button class="btn btn-sm" onclick="applyListSearch()">搜索</button></div>' +
    '<div class="filter-sort"><span>排序</span><select onchange="setListParam(\'sort\',this.value)"><option value="smart"' + (sort === 'smart' ? ' selected' : '') + '>智能推荐</option><option value="new"' + (sort === 'new' ? ' selected' : '') + '>最新更新</option><option value="match"' + (sort === 'match' ? ' selected' : '') + '>匹配最多</option><option value="model"' + (sort === 'model' ? ' selected' : '') + '>按型号</option></select></div></div></div>' +
    '<div class="insight-strip"><span style="display:inline-flex;height:21px;align-items:center;padding:0 7px;border-radius:5px;background:#e6f3bf;font-size:9px;font-weight:700;white-space:nowrap;flex:none">' + icon('sparkles', 13) + ' AI 匹配</span>' +
    '<span>共发现 <b>' + d.pending_matches + ' 组</b>候选，高匹配 <b>' + d.matches_high + ' 组</b>。跨币种比价会提示人工确认。</span><a href="#/matches">查看匹配 ' + icon('arrowRight', 12) + '</a></div>' +
    '<div class="section-bar"><h2>当前盘面 <span>共 ' + res.total + ' 条 · 按 ' + (sort === 'new' ? '最新更新' : sort === 'model' ? '型号' : sort === 'match' ? '匹配最多' : '智能推荐') + '</span></h2><div style="font-size:10px;color:var(--muted)">每页显示 ' + res.total + ' 条</div></div>' +
    resultWord + '<div class="listing-grid">' + res.items.map(listingCardHTML).join('') + '</div>' +
    '<div class="page-note">GPU Computing Server-BidMart · BidMart Community · Developer Byang</div>';
  document.getElementById('page').innerHTML = html;
  const inp = document.getElementById('listSearch');
  if (inp) inp.addEventListener('keydown', e => { if (e.key === 'Enter') { e.preventDefault(); applyListSearch(); } });
}

/* ------------------------------------------------------------------ */
/* Detail + share + attachments                                        */
/* ------------------------------------------------------------------ */
function openModal(html) {
  const root = document.getElementById('modal-root');
  if (!root) return;
  root.innerHTML = '<div class="modal-backdrop" id="modalBackdrop"><div class="modal" role="dialog" aria-modal="true">' + html + '</div></div>';
  const bd = document.getElementById('modalBackdrop');
  bd.addEventListener('click', e => { if (e.target === bd) closeModal(); });
}
function closeModal() { const r = document.getElementById('modal-root'); if (r) r.innerHTML = ''; }
function fileSize(n) {
  n = Number(n || 0);
  if (n >= 1024 * 1024) return (n / 1024 / 1024).toFixed(1) + ' MB';
  if (n >= 1024) return (n / 1024).toFixed(0) + ' KB';
  return n + ' B';
}
function detailAttachmentHTML(a, canManage) {
  const ext = (a.filename.split('.').pop() || '').toUpperCase();
  let prev = '';
  if (a.kind === 'image' && a.url) prev = '<img src="' + esc(a.url) + '" alt="' + esc(a.filename) + '" loading="lazy">';
  else if (a.kind === 'video') prev = '<div class="playmark">▶</div>';
  else prev = '<div class="docword">' + esc(ext.slice(0, 4)) + '</div>';
  const isContract = /合同|协议|contract/i.test(a.filename);
  const desc = a.description || '';
  const buttons = [];
  if (a.can_download !== false && a.download_url) {
    buttons.push('<button type="button" class="att-preview-btn" onclick="openAttachmentPreview(' + Number(a.id) + ')">预览</button>');
    buttons.push('<a class="dl" href="' + esc(a.download_url) + '">' + icon('download', 12) + ' 下载</a>');
  }
  if (canManage) buttons.push('<button type="button" class="att-desc-btn" onclick="openAttachmentDescription(' + Number(a.id) + ')">' + (desc ? '编辑说明' : '添加说明') + '</button>');
  if (canManage) buttons.push('<button type="button" class="att-remove-btn" onclick="openRemoveAttachment(' + Number(a.id) + ')">移除</button>');
  const actions = buttons.length ? '<div class="att-actions">' + buttons.join('') + '</div>' : '';
  return '<div class="attachment' + (isContract ? ' contract' : '') + '">' +
    '<div class="att-head"><div class="att-prev ' + esc(a.kind === 'document' ? 'doc' : a.kind) + '">' + prev + (isContract ? '<span class="tag">合同</span>' : '') + '</div>' +
    '<div class="att-info"><div class="att-name" title="' + esc(a.filename) + '">' + esc(a.filename) + '</div>' +
    '<div class="att-meta"><span class="att-size">' + esc(fileSize(a.size)) + ' · ' + esc(a.kind === 'document' ? '文档' : a.kind === 'image' ? '图片' : '视频') + '</span>' + (a.created_at ? '<span>上传于 ' + esc(a.created_at) + '</span>' : '') + '</div></div></div>' +
    '<div class="att-desc' + (desc ? '' : ' empty') + '"><span class="att-desc-label">说明</span><span class="att-desc-text">' + esc(desc || (canManage ? '尚未填写，点击「添加附件说明」补充用途、版本或注意事项' : '尚未填写说明')) + '</span></div>' +
    actions + '</div>';
}

function previewTableHTML(rows) {
  const body = (rows || []).map(row => '<tr>' + (row || []).map(cell => '<td>' + esc(cell == null ? '' : cell) + '</td>').join('') + '</tr>').join('');
  return '<div class="preview-table-wrap"><table class="data-table preview-table"><tbody>' + body + '</tbody></table></div>';
}
function previewBlocksHTML(blocks) {
  return (blocks || []).map(b => {
    if (b.type === 'table') return previewTableHTML(b.rows);
    if (b.type === 'heading') return '<h4 class="preview-doc-heading">' + esc(b.text || '') + '</h4>';
    return '<p class="preview-doc-p">' + esc(b.text || '').replace(/\n/g, '<br>') + '</p>';
  }).join('') || '<div class="preview-empty">文档中没有可提取的文字内容。</div>';
}
function previewBodyHTML(p) {
  if (!p) return '<div class="preview-empty">暂无预览内容</div>';
  if (p.type === 'unsupported') return '<div class="preview-unsupported"><b>此文件暂不支持在线渲染</b><p>' + esc(p.message || '请下载原件查看。') + '</p></div>';
  if (p.type === 'image') return '<div class="preview-media"><img src="' + esc(p.url) + '" alt="' + esc(p.filename || '图片预览') + '"></div>';
  if (p.type === 'pdf') return '<iframe class="preview-frame" src="' + esc(p.url) + '#view=FitH&toolbar=1" title="PDF 在线预览"></iframe>';
  if (p.type === 'video') return '<div class="preview-media"><video controls preload="metadata" src="' + esc(p.url) + '"></video></div>';
  if (p.type === 'text') return '<pre class="preview-text">' + esc(p.content || '') + (p.truncated ? '\n\n…内容较长，预览仅显示前半部分。' : '') + '</pre>';
  if (p.type === 'table' || p.type === 'spreadsheet') {
    const sheets = p.sheets || [];
    return '<div class="preview-tables">' + (sheets.length ? sheets.map((s, i) => '<div class="preview-sheet"><div class="preview-sheet-title">' + esc(s.name || ('工作表 ' + (i + 1))) + ' · ' + ((s.rows || []).length) + ' 行</div>' + (s.rows && s.rows.length ? previewTableHTML(s.rows) : '<div class="preview-empty">空工作表</div>') + '</div>').join('') : '<div class="preview-empty">表格为空</div>') + '</div>';
  }
  if (p.type === 'document') return '<div class="preview-doc">' + previewBlocksHTML(p.blocks) + '</div>';
  if (p.type === 'slides') {
    const slides = p.slides || [];
    return '<div class="preview-slides">' + (slides.length ? slides.map(s => '<section class="preview-slide"><div class="preview-sheet-title">' + esc(s.name || '') + '</div>' + previewBlocksHTML(s.blocks) + '</section>').join('') : '<div class="preview-empty">演示文稿为空</div>') + '</div>';
  }
  return '<div class="preview-empty">暂无可渲染内容</div>';
}
async function openAttachmentPreview(aid, previewUrl) {
  const url = previewUrl || ('/api/attachments/' + Number(aid) + '/preview');
  openModal('<button class="modal-close" onclick="closeModal()" aria-label="关闭">' + icon('x', 18) + '</button>' +
    '<h3 id="previewTitle">文件在线预览</h3><div class="ms" id="previewSub">正在读取安全预览…</div>' +
    '<div class="att-preview-body" id="attPreviewBody"><div class="preview-loading">正在准备在线预览…</div></div>' +
    '<div class="modal-actions att-preview-actions" id="attPreviewActions"><button class="btn" onclick="closeModal()">关闭</button></div>');
  const modal = document.querySelector('#modal-root .modal'); if (modal) modal.classList.add('preview-modal');
  try {
    const r = await api(url);
    const p = r.preview || {};
    const meta = r.attachment || {};
    const name = p.filename || meta.filename || '文件';
    const t = document.getElementById('previewTitle'); if (t) t.textContent = name;
    const ext = (p.ext || '').toUpperCase();
    const sub = document.getElementById('previewSub'); if (sub) sub.textContent = '在线预览' + (ext ? ' · ' + ext : '') + ' · 从右侧附件打开，不离开当前页面';
    const body = document.getElementById('attPreviewBody'); if (body) body.innerHTML = previewBodyHTML(p);
    const acts = document.getElementById('attPreviewActions');
    if (acts) {
      let extra = '';
      if (['image', 'pdf', 'video'].includes(p.type) && p.url) extra += '<a class="btn btn-sm" href="' + esc(p.url) + '" target="_blank" rel="noopener">新窗口打开</a>';
      if (p.download_url || meta.download_url) extra += '<a class="btn btn-sm btn-dark" href="' + esc(p.download_url || meta.download_url) + '">' + icon('download', 12) + ' 下载原件</a>';
      acts.innerHTML = '<div class="preview-actions-left">' + extra + '</div><button class="btn" onclick="closeModal()">关闭</button>';
    }
  } catch (e) {
    if (e.message === 'unauth') return;
    const body = document.getElementById('attPreviewBody'); if (body) body.innerHTML = '<div class="preview-unsupported"><b>无法预览</b><p>' + esc(e.message || '请稍后重试') + '</p></div>';
    const sub = document.getElementById('previewSub'); if (sub) sub.textContent = '预览失败';
  }
}

function dealBandHTML(l) {
  if (l.direction === 'buy') {
    const p = (l.buyer_profile && typeof l.buyer_profile === 'object') ? l.buyer_profile : {};
    const basis = l.price_basis === 'total' ? '总价' : l.price_basis === 'unit' ? '单台价' : '待确认';
    const preferSell = !!p.rebate_prefer_sell || (!('rebate_prefer_sell' in p) && l.rebate_side === 'sell');
    const acceptBuy = !!p.rebate_accept_buy || (!('rebate_accept_buy' in p) && l.rebate_side === 'buy');
    const mainPref = preferSell ? '卖方返优先' : (acceptBuy ? '买方返可接受' : '待确认');
    const prefSub = [preferSell ? '卖方返优先' : '', acceptBuy ? '买方返可接受 / 兜底' : ''].filter(Boolean).join(' · ') || '原文未提及 / 待确认';
    return '<div class="deal-band buyer-deal-band">' +
      '<div class="deal-cell"><div class="deal-label">目标采购价</div><div class="deal-money">' + amountHTML(l.main_money) + '</div><div class="deal-sub">采购目标价 · ' + esc(qtyText(l)) + '</div></div>' +
      '<div class="deal-cell buyer-basis"><div class="deal-label">价格口径</div><div class="deal-money" style="font-family:var(--font);font-size:26px">' + esc(basis) + '</div><div class="deal-sub">总价 / 单台价 · 编辑页可修改</div></div>' +
      '<div class="deal-cell rebate' + (!preferSell && !acceptBuy ? ' empty' : '') + '"><div class="deal-label">返点偏好</div><div class="deal-money" style="font-size:24px">' + esc(mainPref) + '</div><div class="deal-sub">' + esc(prefSub) + '</div></div></div>';
  }
  const reb = REBATE_PAYER[l.rebate_side] || '待确认';
  const cap = l.direction === 'sell' ? rebateCapOf(l) : null;
  const rebateBase = l.rebate_side === 'buy' ? '买返 · 居间费由买方出' : l.rebate_side === 'sell' ? (cap ? '卖价可返 · 卖方承担' : '卖返 · 居间费由卖方出') : l.rebate_side === 'none' ? '无居间费' : '原文未提及 / 待确认';
  const rebateSub = rebateBase + (cap ? ' · 上限 ' + moneyText([cap]) + '/' + (l.quantity_unit || '套') : '');
  return '<div class="deal-band">' +
    '<div class="deal-cell"><div class="deal-label">主合同金额' + ((l.main_money || []).length > 1 ? ' <em>组合付款</em>' : '') + '</div><div class="deal-money">' + amountHTML(l.main_money) + '</div><div class="deal-sub">' + ((l.main_money || []).length > 1 ? '原币并列 · 不自动折算合计' : (moneyText(l.main_money) || '—')) + '</div></div>' +
    '<div class="deal-cell"><div class="deal-label">原单居间合同金额</div><div class="deal-money">' + amountHTML(l.commission_money) + '</div><div class="deal-sub">' + ((l.commission_money || []).length ? '原单中间方 · 买家另签居间合同' : '原文未提及 / 待确认') + '</div></div>' +
    '<div class="deal-cell rebate' + (l.rebate_side === 'pending' ? ' empty' : '') + '"><div class="deal-label">居间费承担方</div><div class="deal-money">' + esc(reb) + '</div><div class="deal-sub">' + esc(rebateSub) + '</div></div></div>';
}

function configSheetHTML(l) {
  const cfg = l && l.config_sheet;
  if (!cfg || typeof cfg !== 'object' || !Array.isArray(cfg.items) || !cfg.items.length) return '';
  const chips = (cfg.highlights || []).filter(Boolean).map(x => '<span class="config-chip">' + esc(x) + '</span>').join('');
  const rows = cfg.items.map((x, i) => '<tr>' +
    '<td data-label="项 / 类别"><span class="config-seq">' + String(i + 1).padStart(2, '0') + '</span> ' + esc(x.category || '配置') + '</td>' +
    '<td data-label="SMC 料号"><span class="config-part">' + esc(x.part_no || '') + '</span></td>' +
    '<td data-label="物料描述">' + esc(x.description || '') + '</td>' +
    '<td data-label="数量" class="config-qty">×' + esc(x.qty == null ? '' : x.qty) + '</td>' +
  '</tr>').join('');
  const notes = (cfg.notes || []).filter(Boolean).map(x => '<div>' + esc(x) + '</div>').join('');
  return '<section class="panel config-sheet-panel" id="configSheet">' +
    '<h2 class="panel-title">服务器配置单 <span class="meta">' + esc(cfg.scope || '单台 BOM') + ' · ' + cfg.items.length + ' 项</span></h2>' +
    '<div class="config-sheet-head"><div class="config-sheet-title">' + esc(cfg.title || '服务器配置单') + '</div>' +
      (cfg.subtitle ? '<div class="config-sheet-sub">' + esc(cfg.subtitle) + '</div>' : '') +
      (chips ? '<div class="config-sheet-chips">' + chips + '</div>' : '') + '</div>' +
    '<div class="table-wrap config-table-wrap"><table class="data-table config-table"><thead><tr><th>项 / 类别</th><th>SMC Product ID</th><th>SMC Material Description</th><th class="config-qty">Qty</th></tr></thead><tbody>' + rows + '</tbody></table></div>' +
    (notes ? '<div class="config-sheet-notes">' + notes + '</div>' : '') +
    '<div class="config-sheet-source">配置来源：' + esc(cfg.source || '附件截图识别') + '</div>' +
  '</section>';
}

function buyerProfileDetailHTML(l) {
  if (!l || l.direction !== 'buy') return '';
  const p = (l.buyer_profile && typeof l.buyer_profile === 'object') ? l.buyer_profile : {};
  const reqs = Array.isArray(p.requirements) ? p.requirements : [];
  const aSign = p.trade_structure === 'a_sign_b_pay';
  const hasStructure = !!p.trade_structure;
  if (!hasStructure && !reqs.length && !p.external_requirements && !p.internal_note && !p.final_buyer_internal && !p.signing_company) return '';
  const levelLabel = x => x === 'hard' ? '硬性' : x === 'negotiable' ? '可谈' : '优先';
  const reqHtml = reqs.map(x => '<div class="buyer-detail-req"><div class="buyer-detail-req-tags"><span class="buyer-detail-tag level ' + esc(x.level || 'priority') + '">' + levelLabel(x.level) + '</span><span class="buyer-detail-tag">' + esc(x.category || '其他') + '</span><span class="buyer-detail-tag ' + (x.visibility === 'public' ? 'public' : 'private') + '">' + (x.visibility === 'public' ? '对外可见' : '仅内部') + '</span></div><div class="buyer-detail-req-text">' + esc(x.text || '') + '</div></div>').join('');
  let html = '<section class="panel buyer-detail-panel"><h2 class="panel-title">采购方与交易结构 <span class="meta">' + (aSign ? 'A签B付 · 代采' : (hasStructure ? '直接采购' : '交易结构待确认')) + '</span></h2>';
  if (aSign) {
    html += '<div class="buyer-detail-flow"><div class="buyer-detail-node buyer"><b>最终买家 · B方</b><small>实际付款 · 可现场验资</small></div><span class="buyer-detail-arrow">→</span><div class="buyer-detail-node agent"><b>签约公司 · A方</b><small>由最终买家安排 · 负责签约</small></div><span class="buyer-detail-arrow">→</span><div class="buyer-detail-node seller"><b>卖方</b><small>与 A 方签合同</small></div></div>' +
      '<div class="buyer-detail-facts"><div><span>最终买家 / 实际付款方 <i class="buyer-detail-tag private">仅内部</i></span><b>' + esc(p.final_buyer_internal || '待补充') + '</b></div><div><span>签约公司（A方）</span><b>' + esc(p.signing_company || '由最终买家安排，名称待补充') + '</b></div><div><span>付款主体（B方）</span><b>' + (p.payment_party === 'signing_company' ? '签约公司' : '最终买家 · 固定') + '</b></div></div>' +
      '<div class="buyer-detail-checks">' +
        (p.agent_agreement_confirm ? '<span>✓ 接受《代采协议》安排</span>' : '') +
        (p.final_buyer_not_sign ? '<span>✓ 最终买家不直接签合同，由签约公司签署</span>' : '') +
        (p.license_not_online ? '<span>✓ 最终买家不线上提供营业执照</span>' : '') +
        (p.onsite_verification ? '<span>✓ 可现场配合验资</span>' : '') +
      '</div>';
  }
  if (p.rebate_prefer_sell || p.rebate_accept_buy) {
    html += '<div class="buyer-detail-rebate"><span class="k">返点偏好</span>' + (p.rebate_prefer_sell ? '<span class="buyer-rebate-pill">✓ 卖方返 <small>优先</small></span>' : '') + (p.rebate_accept_buy ? '<span class="buyer-rebate-pill">✓ 买方返 <small>可接受 / 兜底</small></span>' : '') + '</div>';
  }
  if (reqs.length) html += '<div class="buyer-detail-sub">买方特殊 / 强制要求 <span class="meta">' + reqs.length + ' 条 · 可编辑</span></div><div class="buyer-detail-reqs">' + reqHtml + '</div>';
  if (p.external_requirements) html += '<div class="buyer-detail-note public"><b>对外要求说明</b><span class="buyer-detail-tag public">对外可见</span><p>' + esc(p.external_requirements) + '</p></div>';
  if (p.internal_note) html += '<div class="buyer-detail-note private"><b>内部备注</b><span class="buyer-detail-tag private">仅内部可见</span><p>' + esc(p.internal_note) + '</p></div>';
  html += '</section>';
  return html;
}

async function showDetail(lid) {
  const seq = ++routeSeq;
  renderShell('listings', '<a href="#/listings">供需盘</a> / 供需详情', '<div class="loading">正在加载供需单…</div>');
  let r;
  try { r = await api('/api/listings/' + lid); }
  catch (e) { if (e.message !== 'unauth' && seq === routeSeq) document.getElementById('page').innerHTML = '<div class="empty-state"><b>无法打开供需单</b>' + esc(e.message) + '</div>'; return; }
  if (seq !== routeSeq) return;
  const l = r.item; currentListing = l;
  quotePanelState = { listingId: l.id, data: null };
  try { quotePanelState.data = await fetchQuotesPaged(l.id, { q: '', status: 'all', sort: 'newest', page: 1, pageSize: 1 }); }
  catch (e) { if (e.message === 'unauth') return; quotePanelState.data = null; }
  if (seq !== routeSeq) return;
  const canManage = !!l.can_manage;
  const canDelete = l.can_delete !== undefined ? !!l.can_delete : canManage;
  document.querySelector('.crumb').innerHTML = '<b>供需详情</b>';
  const qty = qtyText(l);
  const loc = tradeLoc(l);
  const supply = supplyInfo(l);
  const isModule = l.product_form === '模组';
  const rebateCap = l.direction === 'sell' ? rebateCapOf(l) : null;
  const curList = allCurrencies(l).join(' / ') || '未提及';
  const priceBasis = l.price_basis === 'total' ? '总价' : l.price_basis === 'unit' ? (isModule || l.quantity_unit === '套' ? '单套价' : '单台价') : '待确认';
  const reqs = l.requirements || [];
  const flow = l.flow_steps || [];
  const atts = l.attachments || [];
  const matches = l.matches || [];
  const share = l.share;
  const shareActive = !!(share && !share.revoked);
  const shareLinkHtml = shareActive
    ? '<div class="share-link">' + esc((location.origin + share.url).replace(/^https?:\/\/[^/]+/, '')) + '</div>'
    : (share && share.revoked ? '<div class="share-link">分享链接已撤销</div>' : '<div class="share-link">尚未生成分享链接</div>');
  const field = (k, v, pending) => '<div class="data-item"><div class="k">' + esc(k) + '</div><div class="v' + (pending ? ' pending' : '') + '">' + esc(v) + '</div></div>';

  const flowHtml = flow.length ? '<div class="flowsteps">' + flow.map((s, i) => {
    const name = typeof s === 'string' ? s : (s.title || '');
    return '<div class="flowstep"><div class="dot">' + (i + 1) + '</div><div class="name">' + esc(name) + '</div></div>';
  }).join('') + '</div>' : '<div style="font-size:11px;color:var(--muted)">尚未填写交易流程</div>';
  const reqHtml = reqs.length ? '<div class="reqrow">' + reqs.map(x => '<span class="req">' + esc(x) + '</span>').join('') + '</div>' : '<div style="font-size:10px;color:var(--subtle);margin-top:7px">未填写交易强制条件</div>';
  const buyerProfileObj = (l.buyer_profile && typeof l.buyer_profile === 'object') ? l.buyer_profile : {};
  const hasStructuredBuyerReq = l.direction === 'buy' && Array.isArray(buyerProfileObj.requirements) && buyerProfileObj.requirements.length > 0;
  const reqHtmlFinal = hasStructuredBuyerReq ? '<div style="font-size:10.5px;color:var(--muted);margin-top:7px">公开要求已按条目展示在下方「采购方与交易结构 → 买方特殊 / 强制要求」。</div>' : reqHtml;
  const matchesHtml = matches.length ? matches.slice(0, 4).map(m => {
    const o = l.direction === 'sell' ? m.demand : m.supply;
    return '<a class="match-item" href="#/listing/' + o.id + '"><div class="match-score">' + m.score + '<small>匹配度</small></div><div><div class="match-title">' + esc(o.code) + ' · ' + esc(o.title) + '</div><div class="match-desc">' + esc((DIR_LABEL[o.direction] || '') + ' · ' + qtyText(o)) + (m.reasons && m.reasons[0] ? ' · ' + esc(m.reasons[0]) : '') + '</div></div></a>';
  }).join('') : '<div style="font-size:10px;color:var(--muted)">暂无匹配。补齐型号、数量和价格条件后，匹配引擎会自动重新计算。</div>';
  const attachmentsPanel = '<section class="panel attachments-panel"><div class="panel-title" style="justify-content:space-between">附件 <span class="meta" style="margin-left:0">' + atts.length + ' 个 · 可预览 / 下载 · 显示完整文件名与说明</span>' + (atts.length ? '<button class="btn btn-sm" style="margin-left:auto" onclick="downloadAllAttachments(' + l.id + ')">' + icon('download', 12) + ' 打包下载</button>' : '') + '</div>' +
    (atts.length ? '<div class="att-list">' + atts.map(a => detailAttachmentHTML(a, canManage)).join('') + '</div>' : '<div style="font-size:11px;color:var(--muted);padding:4px 0">暂无附件。可上传图片、视频、PDF / Word / Excel 合同模板。</div>') +
    (canManage
      ? '<div class="upload-line"><label class="btn btn-sm" style="cursor:pointer">' + icon('plus', 12) + ' 添加附件<input id="fileInput" type="file" multiple hidden></label><span style="font-size:10px;color:var(--subtle)">图片 / 视频 / PDF / Word / Excel；上传时可逐文件填写说明，上传后也可随时编辑。</span></div>'
      : '<div class="readonly-line">只读查看 · 仅建立人、供需信息来源关联账号或超级管理员可添加或移除附件</div>') + '</section>';
  const html = '<div style="margin-bottom:9px;font-size:11.5px;color:var(--muted)"><a href="#/listings">← 供需盘</a> <span style="color:#b7c2c9">/</span> ' + esc(modelTitle(l)) + ' <span style="color:#b7c2c9">/</span> <b>' + esc(l.code) + '</b></div>' +
    '<div class="detail-head"><div><div class="detail-badges"><div class="detail-badge-line">' + dirBadge(l) + (supply ? supplyBadgeHTML(l, false) : '') + '<span class="id-code">' + esc(l.code) + '</span></div>' +
    '<div class="detail-badge-line detail-tags-line"><span class="badge b-blue">' + esc(loc) + '</span>' + goodsTagsOf(l).map(t => '<span class="badge b-ok goods-badge">' + esc(t) + '</span>').join('') + ([(l.main_money || []).length > 1 ? '<span class="badge b-warn">组合付款</span>' : ''].join('')) + rebateBadge(l) + (l.is_featured ? '<span class="key-rec-badge detail-key-rec">★ 重点推荐</span>' : '') + (canManage ? statusPicker(l) : statusBadge(l)) + '</div></div>' +
    '<h1>' + esc(modelTitle(l)) + '<span>' + esc(qty) + '</span></h1>' +
    '<div class="detail-sub">供需单建立人：' + esc(creatorName(l)) + ' · 更新于 ' + esc(l.updated_at || l.created_at || '') + '</div>' +
    (l.info_source ? '<div class="detail-info-source"><span class="info-source-label">供需信息来源</span><b>' + esc(l.info_source) + '</b><em>' + (l.info_source_user_id ? '已关联内部账号 · 可协同编辑' : '仅登录用户可见') + '</em></div>' : '') +
    (supply && supply.cycle ? '<div class="detail-supply-cycle"><span>期货供货周期</span><b>' + esc(supply.cycle) + '</b></div>' : '') + '</div>' +
    '<div class="detail-actions">' + (canManage
      ? '<a class="btn btn-sm" href="#/intake?edit=' + l.id + '">' + icon('edit', 13) + ' 编辑</a>'
      : '<span class="readonly-badge">只读查看</span>') +
    '<button class="btn btn-sm" onclick="openQuoteModal()">' + icon('share', 13) + ' 生成客户报价</button>' +
    '<button class="btn btn-sm btn-dark" onclick="openPdfModal(' + l.id + ')">' + icon('fileDown', 13) + ' 导出 PDF</button></div></div>' +
    dealBandHTML(l) + saleNotesHTML(l) + attachmentsPanel +
    '<div class="detail-grid"><div class="detail-col">' + buyerProfileDetailHTML(l) +
    '<section class="panel"><h2 class="panel-title">交易方式 <span class="meta">币种与交易地独立 · 可编辑</span></h2>' + scheduleHTML(l) + '<div class="data-grid">' +
      field('交易地', loc, !loc || loc === '交易地待确认' || loc === '待确认') +
      (supply ? field('供货类型', supply.label, false) : '') +
      field('结算币种', curList, false) +
      field(l.direction === 'buy' ? '价格口径' : '报价口径', priceBasis, l.price_basis === 'pending' || !l.price_basis) +
      (l.direction === 'buy'
        ? field('是否同意握手单', l.can_split ? '同意' : '不同意', false) +
          (l.can_split ? field('握手单数量', l.split_min ? (l.split_min + ' ' + (l.quantity_unit || '台')) : '待补充', !l.split_min) : '')
        : field('拆包', l.can_split ? ('可拆，最低 ' + (l.split_min || '—') + ' ' + (l.quantity_unit || '台')) : '未提及', !l.can_split)) +
      field('上限价', (l.cap_money || []).length ? moneyText(l.cap_money) : '未提及', !(l.cap_money || []).length) +
      (rebateCap ? field('卖价可返上限（每' + (l.quantity_unit || '套') + '）', moneyText([rebateCap]), false) : '') +
      field('发票 / 税务要求', l.invoice_mode || '未填写', !l.invoice_mode) +
      '</div><div style="margin-top:10px"><div style="font-size:10px;color:var(--muted);margin-bottom:5px">交易强制条件</div>' + reqHtmlFinal + '</div></section>' +
    '<section class="panel"><h2 class="panel-title">交易流程 <span class="meta">原文拆分 ' + flow.length + ' 步</span></h2>' + flowHtml + '</section>' +
    '<section class="panel"><h2 class="panel-title">设备与数量 <span class="meta">GPU 型号库可搜索、可新增</span></h2><div class="data-grid">' +
      (l.product_form ? field('商品形态', l.product_form, false) : '') + field('品牌', l.brand || '未提及', !l.brand) + field('GPU 型号', l.gpu_model || '未确认', !l.gpu_model) + field('品类', l.gpu_category || '未提及', !l.gpu_category) +
      field('规格', l.spec || '未提及', !l.spec) + (isModule ? '' : field('CX 硬件', cxLabel(l.cx_version), !l.cx_version)) + field(l.quantity_max == null && l.quantity == null && l.quantity_min != null ? '起订量' : '数量', qty, false) +
      (goodsTagsOf(l).length ? field('货物属性 / 通道', goodsTagsOf(l).join(' / '), false) : '') +
      '</div></section>' +
    (isModule ? '' : configSheetHTML(l)) +
    (l.raw_text ? '<section class="panel"><h2 class="panel-title">原始消息 <span class="meta">原文快照 · 不可篡改</span></h2><blockquote class="quote-box">' + esc(l.raw_text) + '</blockquote><div class="quote-meta"><span>供需单建立人：' + esc(creatorName(l)) + '</span><span>·</span><span>创建：' + esc(l.created_at || '—') + '</span></div></section>' : '') +
    '</div><div class="detail-col detail-side">' +
    '<section class="panel"><h2 class="panel-title">匹配的' + (l.direction === 'sell' ? '采购需求' : '出售供给') + ' <span class="meta">' + matches.length + ' 条</span></h2>' + matchesHtml + '</section>' +
    '<section class="panel share-panel quote-panel" id="quotePanel">' + quotePanelHTML(l, quotePanelState.data) + '</section>' +
    '<div class="page-note">GPU Computing Server-BidMart · BidMart Community</div></div></div>' +
    (canDelete ? '<div class="detail-danger-row"><button class="btn btn-sm danger" onclick="deleteListing(' + l.id + ')">' + icon('trash', 13) + ' 删除供需单</button><span>删除后仅从盘面隐藏，不再向用户显示；附件、分享与全部数据需管理员在「删除管理」页二次确认后才会彻底清除，管理员也可恢复显示。</span></div>' : '');
  document.getElementById('page').innerHTML = html;
  const fi = document.getElementById('fileInput');
  if (fi) fi.addEventListener('change', ev => uploadDetailFiles(ev, l.id));
}

async function changeStatus(lid, status) {
  try { await api('/api/listings/' + lid, jsonBody('PATCH', { status })); toast('状态已更新'); showDetail(lid); }
  catch (e) { if (e.message !== 'unauth') toast(e.message); }
}
async function deleteListing(lid) {
  const l = currentListing && currentListing.id === lid ? currentListing : null;
  const label = l ? l.code + ' · ' + modelTitle(l) : '这条供需单';
  if (!confirm('确认删除 ' + label + ' 吗？\n删除后该供需单将从盘面隐藏，不再向用户显示。\n管理员可在「删除管理」页核对后二次确认彻底清除；在此之前也可以恢复显示。')) return;
  try {
    await api('/api/listings/' + lid, { method: 'DELETE' });
    currentListing = null;
    toast('供需单已从盘面移除，等待管理员二次确认后彻底清除');
    location.hash = '#/listings';
  } catch (e) { if (e.message !== 'unauth') toast(e.message); }
}

let pendingUploadFiles = [];
let pendingUploadListingId = null;
let pendingUploadMode = 'detail';
function attachmentUiContext() {
  if (document.getElementById('editAttachmentsSection') && intakeState.editId && intakeState.parsed && Number(intakeState.parsed.id) === Number(intakeState.editId)) {
    return { mode: 'edit', listing: intakeState.parsed };
  }
  return { mode: 'detail', listing: currentListing };
}
function editAttachmentsPanel(l) {
  const atts = (l && l.attachments) || [];
  return '<section class="panel edit-attachments-panel"><div class="panel-title" style="justify-content:space-between"><span class="att-panel-title">附件管理</span> <span class="meta" style="margin-left:0">' + atts.length + ' 个 · 可上传、编辑说明、预览、下载或移除</span>' + (atts.length ? '<button class="btn btn-sm" style="margin-left:auto" onclick="downloadAllAttachments(' + Number(l.id) + ')">' + icon('download', 12) + ' 打包下载</button>' : '') + '</div>' +
    (atts.length ? '<div class="att-list">' + atts.map(a => detailAttachmentHTML(a, true)).join('') + '</div>' : '<div style="font-size:11px;color:var(--muted);padding:4px 0">暂无附件。可在编辑供需单时直接上传，上传后填写说明；保存前移除只影响附件，不会丢失当前表单内容。</div>') +
    '<div class="upload-line"><label class="btn btn-sm" style="cursor:pointer">' + icon('plus', 12) + ' 添加附件<input id="editAttInput" type="file" multiple hidden></label><span style="font-size:10px;color:var(--subtle)">图片 / 视频 / PDF / Word / Excel；上传时可逐文件填写说明，上传后也可随时编辑。</span></div></section>';
}
function bindEditAttachments(root) {
  const input = (root || document).querySelector('#editAttInput');
  if (input) input.addEventListener('change', ev => uploadDetailFiles(ev, intakeState.editId, 'edit'));
}
async function refreshEditAttachments(lid) {
  const r = await api('/api/listings/' + lid);
  if (intakeState.editId === lid && intakeState.parsed) intakeState.parsed.attachments = r.item.attachments || [];
  const box = document.getElementById('editAttachmentsSection');
  if (box && intakeState.parsed) { box.innerHTML = editAttachmentsPanel(intakeState.parsed); bindEditAttachments(box); }
}
async function refreshAttachmentContext(lid, mode) {
  if (mode === 'edit') await refreshEditAttachments(lid); else await showDetail(lid);
}
function uploadDetailFiles(ev, lid, mode = 'detail') {
  const files = Array.from(ev.target.files || []);
  ev.target.value = '';
  if (!files.length) return;
  pendingUploadFiles = files;
  pendingUploadListingId = lid;
  pendingUploadMode = mode;
  openModal('<button class="modal-close" onclick="closeModal()" aria-label="关闭">' + icon('x', 18) + '</button>' +
    '<h3>上传附件</h3><div class="ms">已选择 ' + files.length + ' 个文件。可为每个附件填写用途、版本或注意事项；说明最长 300 字，上传后仍可编辑。</div>' +
    '<div class="att-upload-list">' + files.map((f, i) => '<div class="att-upload-row"><div class="att-upload-name"><b>' + esc(f.name) + '</b><span>' + esc(fileSize(f.size)) + '</span></div><textarea id="att-upload-desc-' + i + '" class="att-desc-editor" maxlength="300" rows="2" placeholder="附件说明（可选），例如：双方签署版合同模板 / B300 4T 实拍配置表 / 该版本已脱敏"></textarea></div>').join('') + '</div>' +
    '<div class="modal-actions"><button class="btn" onclick="closeModal()">取消</button><button class="btn btn-dark" id="uploadAttachmentsSubmit" onclick="submitUploadAttachments(' + Number(lid) + ')">' + icon('plus', 14) + ' 确认上传 ' + files.length + ' 个附件</button></div>');
}

async function submitUploadAttachments(lid) {
  const files = pendingUploadFiles.slice();
  if (!files.length || pendingUploadListingId !== lid) return;
  const mode = pendingUploadMode;
  const btn = document.getElementById('uploadAttachmentsSubmit');
  if (btn) { btn.disabled = true; btn.textContent = '正在上传…'; }
  const fd = new FormData();
  files.forEach((f, i) => {
    fd.append('files', f);
    const input = document.getElementById('att-upload-desc-' + i);
    fd.append('descriptions', input ? input.value.trim() : '');
  });
  try {
    await api('/api/listings/' + lid + '/attachments', { method: 'POST', body: fd });
    pendingUploadFiles = []; pendingUploadListingId = null; pendingUploadMode = 'detail';
    closeModal(); toast('已上传 ' + files.length + ' 个附件'); await refreshAttachmentContext(lid, mode);
  } catch (e) {
    if (e.message !== 'unauth') toast(e.message);
    if (btn) { btn.disabled = false; btn.textContent = '确认上传 ' + files.length + ' 个附件'; }
  }
}

function openAttachmentDescription(aid) {
  const ctx = attachmentUiContext(), listing = ctx.listing;
  const a = listing && (listing.attachments || []).find(x => Number(x.id) === Number(aid));
  if (!listing || !a) { toast('附件不存在或页面已更新，请刷新后重试'); return; }
  openModal('<button class="modal-close" onclick="closeModal()" aria-label="关闭">' + icon('x', 18) + '</button>' +
    '<h3>' + (a.description ? '编辑附件说明' : '添加附件说明') + '</h3><div class="ms">' + esc(listing.code || '') + ' · ' + esc(a.filename) + '</div>' +
    '<div class="attach-note-editor"><label for="attachmentDescriptionInput">附件说明</label><textarea id="attachmentDescriptionInput" maxlength="300" rows="4" placeholder="说明这个附件的用途、版本或注意事项，例如：购销合同模板，签署前请核对主体与数量。">' + esc(a.description || '') + '</textarea><div class="attach-note-help"><span>用于在供需详情与对外分享 H5 中说明文件用途，不影响文件名。</span><b id="attachmentDescriptionCount">' + (a.description || '').length + ' / 300</b></div></div>' +
    '<div class="modal-actions"><button class="btn" onclick="closeModal()">取消</button><button class="btn btn-dark" id="attachmentDescriptionSubmit" onclick="submitAttachmentDescription(' + Number(aid) + ',' + Number(listing.id) + ',\'' + ctx.mode + '\')">' + icon('check', 14) + ' 保存说明</button></div>');
  const input = document.getElementById('attachmentDescriptionInput');
  if (input) input.addEventListener('input', () => { const c = document.getElementById('attachmentDescriptionCount'); if (c) c.textContent = input.value.length + ' / 300'; });
}

async function submitAttachmentDescription(aid, lid, mode = 'detail') {
  const input = document.getElementById('attachmentDescriptionInput');
  const description = input ? input.value.trim() : '';
  const btn = document.getElementById('attachmentDescriptionSubmit');
  if (btn) { btn.disabled = true; btn.textContent = '正在保存…'; }
  try {
    await api('/api/attachments/' + Number(aid), jsonBody('PATCH', { description }));
    closeModal(); toast(description ? '附件说明已保存' : '附件说明已清空'); await refreshAttachmentContext(lid, mode);
  } catch (e) {
    if (e.message !== 'unauth') toast(e.message);
    if (btn) { btn.disabled = false; btn.textContent = '保存说明'; }
  }
}

function openRemoveAttachment(aid) {
  const ctx = attachmentUiContext(), listing = ctx.listing;
  const a = listing && (listing.attachments || []).find(x => Number(x.id) === Number(aid));
  if (!listing || !a) { toast('附件不存在或页面已更新，请刷新后重试'); return; }
  openModal('<button class="modal-close" onclick="closeModal()" aria-label="关闭">' + icon('x', 18) + '</button>' +
    '<h3>移除附件</h3><div class="ms">' + esc(listing.code || '') + ' · ' + esc(listing.title || '') + '</div>' +
    '<div class="purge-summary"><div><span>待移除文件</span><b style="font-size:12px;overflow-wrap:anywhere">' + esc(a.filename) + '</b></div><div><span>文件类型</span><b>' + esc((a.filename.split('.').pop() || '').toUpperCase() || '文件') + '</b></div><div><span>文件大小</span><b>' + esc(fileSize(a.size)) + '</b></div></div>' +
    '<div class="purge-warning"><b>移除后立即从当前供需单与文件库隐藏</b>此操作只隐藏附件并保留审计与磁盘历史原件，不会删除整张供需单；之后仍可重新上传附件。仅发布人或超级管理员可移除。</div>' +
    '<div class="modal-actions"><button class="btn" onclick="closeModal()">取消</button><button class="btn danger" id="removeAttachmentSubmit" onclick="submitRemoveAttachment(' + Number(aid) + ',' + Number(listing.id) + ',\'' + ctx.mode + '\')">' + icon('trash', 14) + ' 确认移除附件</button></div>');
}

async function submitRemoveAttachment(aid, lid, mode = 'detail') {
  const btn = document.getElementById('removeAttachmentSubmit');
  if (btn) { btn.disabled = true; btn.textContent = '正在移除…'; }
  try {
    await api('/api/attachments/' + Number(aid), { method: 'DELETE' });
    closeModal(); toast('附件已移除');
    await refreshAttachmentContext(lid, mode);
  } catch (e) {
    if (e.message !== 'unauth') toast(e.message);
    if (btn) { btn.disabled = false; btn.textContent = '确认移除附件'; }
  }
}

async function downloadAllAttachments(lid) {
  try {
    const res = await fetch('/api/attachments/download-zip', jsonBody('POST', { listing_id: lid }));
    if (res.status === 401) { showLogin(); return; }
    if (!res.ok) throw new Error('打包下载失败');
    const blob = await res.blob();
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a'); a.href = url; a.download = 'bidmart-' + lid + '-attachments.zip'; document.body.appendChild(a); a.click(); a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 15000);
  } catch (e) { toast(e.message || '打包下载失败'); }
}

function copyText(text) {
  if (navigator.clipboard && window.isSecureContext) return navigator.clipboard.writeText(text);
  return new Promise((resolve, reject) => {
    try { const ta = document.createElement('textarea'); ta.value = text; ta.style.position = 'fixed'; ta.style.opacity = '0'; document.body.appendChild(ta); ta.select(); document.execCommand('copy'); ta.remove(); resolve(); }
    catch (e) { reject(e); }
  });
}

/* v1.4.0: layered customer quotes. Price snapshot is immutable; only buyer
   label, attachment switch and lifecycle settings can be edited. */
function quoteUser() { return state.user || {}; }
function quoteUserName() { return String(quoteUser().display_name || quoteUser().username || '未知账号'); }
function quoteAvatarInitial(name) {
  const s = String(name || '').trim();
  return s ? s.slice(0, 1).toUpperCase() : '?';
}
function canManageQuote(q) {
  const u = quoteUser();
  return !!(q && (Number(q.created_by_id) === Number(u.id || 0) || u.role === 'superadmin'));
}
function canRevokeQuote(q) {
  const u = quoteUser();
  return !!(q && (Number(q.created_by_id) === Number(u.id || 0) || ['admin', 'superadmin'].includes(u.role)));
}
function quoteCreatorHTML(name, sm, createdById) {
  const me = createdById !== undefined && createdById !== null ? Number(createdById) === Number(quoteUser().id || 0) : String(name || '') === quoteUserName();
  return '<span class="qm-avatar' + (sm ? ' sm' : '') + (me ? '' : ' alt') + '">' + esc(quoteAvatarInitial(name)) + '</span>';
}
function quoteStatusLabel(q) {
  if (q.status === 'revoked' || q.revoked) return '已撤销';
  if (q.status === 'expired') return '已过期';
  return '有效';
}
function quoteShareUrl(q) { return location.origin + '/s/' + q.token; }
function copyQuoteLink(token) {
  copyText(location.origin + '/s/' + token)
    .then(() => toast('客户 H5 链接已复制'))
    .catch(() => toast('复制失败，请手动选择链接'));
}
function quoteModeText(q) {
  if (q.price_mode === 'buy_split') return '买返 · 居间合同分列';
  if (q.price_mode === 'sell_merged') return (q.base_commission_money || []).length ? '卖返 · 合并居间' : '卖返 · 并入主合同';
  if (q.price_mode === 'sell_capped') {
    const p = q.pricing || {};
    if (p.all_buyer_rebate) return '卖价可返 · 全部买家返';
    if (Number(p.extra_commission_count || (q.extra_commission_money || []).length) > 1) return '卖价可返 · 多份居间分摊';
    return '卖价可返 · 上限分摊';
  }
  return '历史分享';
}
function quoteExtraText(q) {
  const extra = q.extra_commission_money || [];
  if (!extra.length) return '无额外居间';
  const unit = (q.pricing && q.pricing.extra_basis === 'unit') ? ('/' + (q.pricing.rebate_cap_unit || '套')) : '';
  const multi = extra.length > 1;
  const parts = extra.map(x => {
    let text = moneyText([x]);
    if (x.merge_target === 'main') text += '（并入主合同）';
    else if (x.merge_target === 'original') text += '（并入原单居间）';
    else if (q.pricing && q.pricing.all_buyer_rebate) text += '（全部买家返）';
    return text;
  });
  return parts.join(' + ') + unit + (multi ? ' · 共 ' + extra.length + ' 份' : '');
}
function quoteCardHTML(q, opts) {
  const o = opts || {};
  const status = quoteStatusLabel(q);
  const active = status === '有效';
  const highlighted = !!o.highlight;
  const canManage = canManageQuote(q);
  const canRevoke = canRevokeQuote(q);
  const creator = q.sharer_name || '未知账号';
  const mine = Number(q.created_by_id) === Number(quoteUser().id || 0);
  const creatorTime = q.created_at ? String(q.created_at).slice(0, 16) : '';
  const extra = quoteExtraText(q);
  const mode = quoteModeText(q);
  const id = Number(q.id);
  const qi = quoteTotalInfo(q);
  const qiTotalText = qi.totalText + (qi.unit ? ' / ' + qi.unit : '');
  const qiBreakdown = qi.parts.map(p => p.label + ' ' + moneyText(p.money)).join(' + ');
  const primary = active
    ? '<button type="button" class="quote-action primary" onclick="copyQuoteLink(\'' + jsq(q.token) + '\')">' + icon('copy', 15) + '<span>复制链接</span></button>' +
      '<a class="quote-action" href="' + esc(q.url) + '" target="_blank" rel="noopener">' + icon('external', 15) + '<span>预览 H5</span></a>' +
      '<a class="quote-action" href="/api/quotes/' + id + '/pdf">' + icon('download', 15) + '<span>下载 PDF</span></a>'
    : '<a class="quote-action" href="/api/quotes/' + id + '/pdf">' + icon('download', 15) + '<span>下载 PDF</span></a>' +
      '<button type="button" class="quote-action newquote" onclick="openQuoteModal(' + id + ')">' + icon('plus', 15) + '<span>用此配置新建报价</span></button>';
  const more = active
    ? '<details class="quote-card-more"><summary>更多操作 ' + icon('chevronDown', 14) + '</summary>' +
        '<div class="quote-card-menu">' +
          '<button type="button" class="quote-menu-item" onclick="this.closest(\'details\').open=false;openQuoteModal(' + id + ')"><span class="qmi green">' + icon('plus', 17) + '</span><span class="qmt"><b>用此配置新建报价</b><small>带入买家、额外居间与附件设置；按当前供需单价格生成新链接，旧报价不变</small></span></button>' +
          (canManage ? '<button type="button" class="quote-menu-item" onclick="this.closest(\'details\').open=false;openQuoteSettings(' + id + ')"><span class="qmi blue">' + icon('settings', 17) + '</span><span class="qmt"><b>报价设置</b><small>买家备注、附件预览 / 下载、有效期</small></span></button>' : '') +
        '</div></details>'
    : '';
  return '<article class="quote-card ' + (active ? 'is-active' : 'is-revoked') + (highlighted ? ' is-new' : '') + '">' +
    '<div class="quote-card-head"><div class="quote-buyer">' + esc(q.buyer_label || '未填写报价对象') + (highlighted ? ' <span class="new-tag">新生成</span>' : '') + '</div><span class="quote-status ' + (active ? 'on' : 'off') + '">' + status + '</span></div>' +
    '<div class="quote-card-mode">' + esc(mode) + ' · 追溯码 ' + esc(q.trace_code || '') + '</div>' +
    (qi.total.length
      ? '<div class="quote-total-label">对外总金额' + (qi.unit ? '（每' + esc(qi.unit) + '）' : '') + '</div>' +
        '<div class="quote-formula">' + esc(qiTotalText) + '</div>' +
        (qiBreakdown ? '<div class="quote-total-breakdown">' + esc(qiBreakdown) + '</div>' : '')
      : '<div class="quote-formula">' + esc(q.formula_text || (q.pricing && q.pricing.expression) || '') + '</div>') +
    '<div class="quote-card-detail"><span>额外居间 <b>' + esc(extra) + '</b></span><span class="quote-attach ' + (q.allow_download ? 'on' : 'off') + '">附件预览/下载' + (q.allow_download ? '已开启' : '关闭') + '</span></div>' +
    '<div class="quote-expiry">' + (q.expires_at ? '到期 ' + esc((q.expires_at || '').slice(0, 16)) : '不自动过期') + '</div>' +
    '<div class="quote-creator-row">' + quoteCreatorHTML(creator, true, q.created_by_id) + '<span>生成人 <b>' + esc(creator) + '</b></span>' + (mine ? '<span class="me-tag">我</span>' : '') + '<span class="quote-creator-time">' + esc(creatorTime) + '</span></div>' +
    '<div class="quote-card-divider"></div>' +
    '<div class="quote-primary-actions' + (active ? '' : ' two') + '">' + primary + '</div>' +
    (active && canRevoke ? '<div class="quote-revoke-inline"><button type="button" class="quote-action danger" onclick="revokeQuote(' + id + ')">' + icon('trash', 15) + '<span>撤销报价</span></button></div>' : '') +
    more + '</article>';
}

let quotePanelState = { listingId: null, data: null };
let quoteManagerState = { listingId: null, status: 'all', q: '', creatorId: '', sort: 'newest', page: 1, pageSize: 10, notice: null, data: null };
let quoteManagerTimer = null;

function quoteManagerPageSize() { return window.innerWidth <= 820 ? 5 : 10; }
async function fetchQuotesPaged(lid, st) {
  const qs = new URLSearchParams({ q: st.q || '', status: st.status || 'all', sort: st.sort || 'newest', page: String(st.page || 1), page_size: String(st.pageSize || 10) });
  if (st.creatorId) qs.set('creator_id', String(st.creatorId));
  return api('/api/listings/' + Number(lid) + '/quotes?' + qs.toString());
}
function quotePanelHTML(l, data) {
  const counts = (data && data.counts) || { all: 0, active: 0, revoked: 0, expired: 0 };
  const creator = quoteUserName();
  const share = l.share; const shareActive = !!(share && !share.revoked);
  const legacy = share ? '<div class="legacy-share-box"><div><b>历史分享链接</b><span>' + (shareActive ? '仍有效 · 旧设置保留' : (share.revoked ? '已撤销' : '未启用')) + ' · 升级前通用链接，不参与新报价台账</span></div><div class="share-btns">' + (shareActive ? '<a class="btn btn-sm" href="' + esc(share.url) + '" target="_blank" rel="noopener">打开历史 H5</a>' : '') + '<button class="btn btn-sm" onclick="openShareModal()">历史链接设置</button></div></div>' : '';
  return '<div class="qp-head"><h2 class="qp-title">分享与客户报价</h2><span class="qp-tag">一客一链</span></div>' +
    '<p class="qp-desc">每份报价独立保存买家备注、额外居间与价格快照；H5 / PDF 带生成人姓名与追溯码水印，不带手机号。</p>' +
    '<div class="qp-creator"><div class="qp-avatar">' + esc(quoteAvatarInitial(creator)) + '</div><div class="qp-who"><small>当前生成人</small><b>' + esc(creator) + '</b></div><span class="qp-sign-note">生成后自动署名</span></div>' +
    '<div class="qp-stats"><div class="qp-stat on"><span>有效报价</span><b>' + Number(counts.active || 0) + '</b></div><div class="qp-stat"><span>全部报价</span><b>' + Number(counts.all || 0) + '</b></div><div class="qp-stat"><span>已撤销</span><b>' + Number(counts.revoked || 0) + '</b></div></div>' +
    '<button type="button" class="quote-new-btn qp-generate" id="newQuoteBtn" onclick="openQuoteModal()">' + icon('plus', 16) + '<span>生成客户报价</span></button>' +
    '<div class="qp-route"><span class="auto">生成后自动打开</span><span>进入「客户报价管理」，新报价<b>置顶并标注生成人</b>，可直接复制链接或下载 PDF。</span></div>' +
    '<button type="button" class="quote-manage-all qp-manage" onclick="openQuoteManager()"><span>打开完整报价管理</span><span class="count-pill">全部 ' + Number(counts.all || 0) + ' 条</span><span class="go">→</span></button>' +
    '<div class="qp-manage-hint">全部报价、搜索买家 / 追溯码 / 生成人、状态筛选、排序、分页、撤销与下载都在完整管理页完成。</div>' + legacy;
}

function quoteStatsHTML(st, data) {
  const c = (data && data.counts) || { all: 0, active: 0, revoked: 0, expired: 0 };
  return [['all', '全部报价', c.all], ['active', '有效', c.active], ['revoked', '已撤销', c.revoked], ['expired', '已过期', c.expired]]
    .map(x => '<button type="button" class="qm-stat' + (st.status === x[0] ? ' on' : '') + '" onclick="setQuoteManagerStatus(\'' + x[0] + '\')"><span>' + x[1] + '</span><b>' + Number(x[2] || 0) + '<small>条</small></b></button>').join('');
}
function quoteMoreMenuHTML(q) {
  const id = Number(q.id); const active = quoteStatusLabel(q) === '有效';
  const canManage = canManageQuote(q);
  return '<details class="qm-more"><summary class="qm-mini more">更多</summary><div class="qm-more-menu">' +
    '<button type="button" onclick="this.closest(\'details\').open=false;openQuoteModal(' + id + ')"><b>用此配置新建报价</b><small>带入买家、额外居间与附件设置；按当前供需单价格生成新链接，旧报价不变</small></button>' +
    (canManage ? '<button type="button" onclick="this.closest(\'details\').open=false;openQuoteSettings(' + id + ')"><b>报价设置</b><small>买家备注、附件预览 / 下载、有效期</small></button>' : '') +
    '</div></details>';
}
function quoteManagerActionsHTML(q) {
  const id = Number(q.id); const active = quoteStatusLabel(q) === '有效';
  const canRevoke = canRevokeQuote(q);
  return '<div class="qm-actions">' +
    (active ? '<button type="button" class="qm-mini dark" onclick="copyQuoteLink(\'' + jsq(q.token) + '\')">复制链接</button><a class="qm-mini" href="' + esc(q.url) + '" target="_blank" rel="noopener">预览</a>' : '') +
    '<a class="qm-mini" href="/api/quotes/' + id + '/pdf">PDF</a>' +
    (active ? '' : '<button type="button" class="qm-mini newquote" onclick="openQuoteModal(' + id + ')">新建报价</button>') +
    (active && canRevoke ? '<button type="button" class="qm-mini danger" title="撤销报价" aria-label="撤销报价" onclick="revokeQuote(' + id + ')">撤销</button>' : '') +
    quoteMoreMenuHTML(q) + '</div>';
}
function quoteManagerTableHTML(items) {
  const rows = items.map(q => {
    const status = quoteStatusLabel(q); const active = status === '有效';
    const extra = quoteExtraText(q);
    const notice = quoteManagerState.notice;
    const highlighted = !!(notice && Number(notice.id) === Number(q.id));
    const creator = q.sharer_name || '未知账号';
    const creatorTime = q.created_at ? String(q.created_at).slice(0, 16) : '';
    const me = Number(q.created_by_id) === Number(quoteUser().id || 0);
    return '<tr class="' + (active ? 'qm-active-row' : 'qm-revoked-row') + (highlighted ? ' qm-new-row' : '') + '">' +
      '<td data-label="买家 / 追溯码"><div class="qm-buyer"><b>' + esc(q.buyer_label || '未填写报价对象') + (highlighted ? ' <span class="new-tag">新生成</span>' : '') + '</b><small>' + esc(q.trace_code || '') + '</small></div></td>' +
      '<td data-label="对客户报价口径"><div class="qm-pricing"><b>' + esc((quoteTotalInfo(q).total.length ? quoteTotalInfo(q).totalText + (quoteTotalInfo(q).unit ? ' / ' + quoteTotalInfo(q).unit : '') : (q.formula_text || (q.pricing && q.pricing.expression) || ''))) + '</b><small>' + esc((quoteTotalInfo(q).parts.length ? quoteTotalInfo(q).parts.map(p => p.label + ' ' + moneyText(p.money)).join(' + ') + ' · ' : '') + quoteModeText(q)) + '</small></div></td>' +
      '<td data-label="额外居间（内部）"><span class="qm-extra">' + esc(extra) + '</span></td>' +
      '<td data-label="生成人"><div class="qm-creator-cell">' + quoteCreatorHTML(creator, true, q.created_by_id) + '<div class="qm-creator-name"><b>' + esc(creator) + (me ? ' <span class="me-tag">我</span>' : '') + '</b><small>' + esc(creatorTime) + '</small></div></div></td>' +
      '<td data-label="状态 / 有效期至"><div class="qm-status-cell"><span class="qm-status-pill ' + (active ? 'on' : 'off') + '">' + status + '</span><span class="qm-expiry">' + (q.expires_at ? '到期 ' + esc(q.expires_at.slice(0, 16)) : '不自动过期') + '</span></div></td>' +
      '<td data-label="操作">' + quoteManagerActionsHTML(q) + '</td></tr>';
  }).join('');
  return '<div class="quote-manager-table-wrap"><table class="quote-manager-table"><colgroup><col style="width:15%"><col style="width:24%"><col style="width:12%"><col style="width:11%"><col style="width:14%"><col style="width:24%"></colgroup><thead><tr><th>买家 / 追溯码</th><th>对客户报价口径</th><th>额外居间（内部）</th><th>生成人</th><th>状态 / 有效期至</th><th>操作</th></tr></thead><tbody>' + rows + '</tbody></table></div>';
}
function quotePagerNumbers(pages, current) {
  pages = Math.max(1, Number(pages) || 1); current = Number(current) || 1;
  if (pages <= 7) return Array.from({ length: pages }, (_, i) => i + 1);
  const set = new Set([1, 2, current - 1, current, current + 1, pages - 1, pages].filter(n => n >= 1 && n <= pages));
  const arr = Array.from(set).sort((a, b) => a - b); const out = [];
  for (let i = 0; i < arr.length; i++) { if (i && arr[i] - arr[i - 1] > 1) out.push('…'); out.push(arr[i]); }
  return out;
}
function quoteManagerHTML(l, data) {
  const counts = data.counts || {}; const items = data.items || []; const page = data.page || 1, pages = data.pages || 1, total = data.total || 0, pageSize = data.page_size || 10;
  const start = total ? (page - 1) * pageSize + 1 : 0, end = Math.min(total, page * pageSize);
  const mobile = window.innerWidth <= 820;
  const notice = quoteManagerState.notice;
  const creator = quoteUserName();
  const success = notice
    ? '<div class="qm-success" role="status"><span class="ok">✓</span><div class="txt"><b>客户报价已生成 · 已自动打开完整管理</b><small>新报价已置顶并高亮显示，可立即复制链接、预览 H5 或下载 PDF；生成记录已署名并进入追溯。</small></div><span class="who-pill">' + quoteCreatorHTML(notice.creator || creator, true) + '生成人 ' + esc(notice.creator || creator) + ' · 买家 ' + esc(notice.buyer || '未填写') + '</span><button type="button" class="qm-success-close" onclick="dismissQuoteNotice()" aria-label="关闭生成成功提示">×</button></div>'
    : '';
  const quickTabs = [['all', '全部', counts.all], ['active', '有效', counts.active], ['revoked', '已撤销', counts.revoked], ['expired', '已过期', counts.expired]]
    .map(x => '<button type="button" class="qm-quicktab' + (quoteManagerState.status === x[0] ? ' on' : '') + '" onclick="setQuoteManagerStatus(\'' + x[0] + '\')">' + x[1] + ' <i>' + Number(x[2] || 0) + '</i></button>').join('');
  let creatorOpts = '<option value="">全部生成人</option>';
  (data.creators || []).forEach(c => { creatorOpts += '<option value="' + Number(c.id) + '"' + (String(quoteManagerState.creatorId) === String(c.id) ? ' selected' : '') + '>' + esc(c.name || '未命名账号') + '（' + Number(c.count || 0) + '）</option>'; });
  const list = items.length
    ? (mobile ? '<div class="qm-mobile-list">' + items.map(q => quoteCardHTML(q, { highlight: !!(notice && Number(notice.id) === Number(q.id)) })).join('') + '</div>' : quoteManagerTableHTML(items))
    : '<div class="quote-empty" style="margin:14px 22px"><b>没有匹配的客户报价</b><span>可清空搜索、切换状态，或从其他筛选查看。</span></div>';
  const pnums = quotePagerNumbers(pages, page).map(n => n === '…' ? '<span class="qm-ellipsis">…</span>' : '<button type="button" class="qm-page' + (Number(n) === page ? ' on' : '') + '" onclick="quoteManagerGoPage(' + Number(n) + ')">' + n + '</button>').join('');
  const statusOpts = [['all', '全部状态'], ['active', '有效'], ['revoked', '已撤销'], ['expired', '已过期']].map(x => '<option value="' + x[0] + '"' + (quoteManagerState.status === x[0] ? ' selected' : '') + '>' + x[1] + '</option>').join('');
  const sortOpts = [['newest', '最新创建'], ['oldest', '最早创建']].map(x => '<option value="' + x[0] + '"' + (quoteManagerState.sort === x[0] ? ' selected' : '') + '>' + x[1] + '</option>').join('');
  const pager = mobile
    ? '<button type="button" class="qm-page" ' + (page <= 1 ? 'disabled' : '') + ' onclick="quoteManagerPage(-1)">上一页</button><span class="qm-page-now">' + page + ' / ' + pages + '</span><button type="button" class="qm-page" ' + (page >= pages ? 'disabled' : '') + ' onclick="quoteManagerPage(1)">下一页</button>'
    : '<button type="button" class="qm-page" ' + (page <= 1 ? 'disabled' : '') + ' onclick="quoteManagerPage(-1)">上一页</button>' + pnums + '<button type="button" class="qm-page" ' + (page >= pages ? 'disabled' : '') + ' onclick="quoteManagerPage(1)">下一页</button>';
  const sizeControl = mobile ? '' : '<select class="qm-select qm-page-size" aria-label="每页条数" onchange="setQuoteManagerPageSize(this.value)"><option value="10"' + (Number(pageSize) === 10 ? ' selected' : '') + '>每页 10 条</option><option value="20"' + (Number(pageSize) === 20 ? ' selected' : '') + '>每页 20 条</option></select>';
  return '<div class="quote-manager-sheet-inner">' +
    '<div class="qm-header"><div><h2>客户报价管理</h2><p>' + esc(l.code) + ' · ' + esc(modelTitle(l)) + ' · 本供需单内部报价 · 每份报价均标注生成人</p></div><div class="qm-header-actions"><span class="qm-account-chip">' + quoteCreatorHTML(creator, true) + '当前账号 <b>' + esc(creator) + '</b></span><button type="button" class="qm-ghost" onclick="closeQuoteManager()">返回供需详情</button><button type="button" class="qm-primary" onclick="openQuoteModal()">' + icon('plus', 15) + ' 生成客户报价</button></div></div>' +
    success +
    '<div class="qm-stats">' + quoteStatsHTML(quoteManagerState, data) + '</div>' +
    '<div class="qm-toolbar"><form class="qm-search" onsubmit="applyQuoteManagerSearchNow();return false"><span>' + icon('search', 17) + '</span><input id="qmSearchInput" value="' + esc(quoteManagerState.q) + '" maxlength="80" autocomplete="off" placeholder="搜索买家备注 / 追溯码 / 生成人" oninput="onQuoteManagerSearchInput(this.value)"></form>' +
      '<select class="qm-select qm-creator-select" aria-label="生成人筛选" onchange="setQuoteManagerCreator(this.value)">' + creatorOpts + '</select>' +
      '<select class="qm-select" aria-label="状态筛选" onchange="setQuoteManagerStatus(this.value)">' + statusOpts + '</select>' +
      '<select class="qm-select" aria-label="排序" onchange="setQuoteManagerSort(this.value)">' + sortOpts + '</select></div>' +
    '<div class="qm-quicktabs" aria-label="快速筛选">' + quickTabs + '</div>' +
    list +
    '<div class="qm-footer"><span class="qm-footer-summary">共 ' + Number(total) + ' 条 · 当前第 ' + start + '–' + end + ' 条</span><span class="qm-footer-cap">每页最多 5 条</span><span class="grow"></span>' + sizeControl + '<div class="qm-pager">' + pager + '</div></div>' +
    '</div>';
}
async function refreshQuoteManager(focusSearch) {
  const l = currentListing; if (!l) return;
  if (window.innerWidth <= 820 && Number(quoteManagerState.pageSize) > 5) { quoteManagerState.pageSize = 5; quoteManagerState.page = 1; }
  quoteManagerState.listingId = l.id;
  let data;
  try { data = await fetchQuotesPaged(l.id, quoteManagerState); }
  catch (e) { if (e.message !== 'unauth') toast(e.message); return; }
  quoteManagerState.data = data;
  const sheet = document.getElementById('quoteManagerSheet'); if (!sheet) return;
  sheet.innerHTML = quoteManagerHTML(l, data);
  if (focusSearch) { const inp = document.getElementById('qmSearchInput'); if (inp) { inp.focus(); try { inp.setSelectionRange(inp.value.length, inp.value.length); } catch (e) {} } }
}
function openQuoteManager(opts) {
  const l = currentListing; if (!l) return;
  const o = opts || {};
  const newQuote = o.newQuote ? { id: Number(o.newQuote.id || 0), buyer: o.newQuote.buyer || '未填写报价对象', creator: o.newQuote.creator || quoteUserName() } : null;
  quoteManagerState = { listingId: l.id, status: 'all', q: '', creatorId: '', sort: 'newest', page: 1, pageSize: quoteManagerPageSize(), notice: newQuote, data: null };
  let ov = document.getElementById('quoteManagerOverlay');
  if (!ov) {
    ov = document.createElement('div'); ov.id = 'quoteManagerOverlay'; ov.className = 'quote-manager-backdrop';
    ov.innerHTML = '<div class="quote-manager-sheet" id="quoteManagerSheet"></div>';
    ov.addEventListener('click', e => { if (e.target === ov) closeQuoteManager(); }); document.body.appendChild(ov);
  }
  document.body.classList.add('qm-open');
  refreshQuoteManager();
}
function closeQuoteManager() {
  const ov = document.getElementById('quoteManagerOverlay'); if (ov) ov.remove();
  document.body.classList.remove('qm-open');
  quoteManagerState.notice = null; quoteManagerState.data = null;
}
function dismissQuoteNotice() {
  const l = currentListing, d = quoteManagerState.data;
  quoteManagerState.notice = null;
  const sheet = document.getElementById('quoteManagerSheet');
  if (sheet && l && d) sheet.innerHTML = quoteManagerHTML(l, d);
}
function onQuoteManagerSearchInput(value) {
  quoteManagerState.q = String(value || '').slice(0, 80); quoteManagerState.page = 1;
  clearTimeout(quoteManagerTimer); quoteManagerTimer = setTimeout(() => refreshQuoteManager(true), 280);
}
function applyQuoteManagerSearchNow() { clearTimeout(quoteManagerTimer); const inp = document.getElementById('qmSearchInput'); if (inp) { quoteManagerState.q = inp.value.trim().slice(0, 80); quoteManagerState.page = 1; } refreshQuoteManager(true); }
function setQuoteManagerStatus(status) { quoteManagerState.status = status; quoteManagerState.page = 1; refreshQuoteManager(); }
function setQuoteManagerCreator(value) { quoteManagerState.creatorId = String(value || ''); quoteManagerState.page = 1; refreshQuoteManager(); }
function setQuoteManagerSort(sort) { quoteManagerState.sort = sort; quoteManagerState.page = 1; refreshQuoteManager(); }
function setQuoteManagerPageSize(size) { quoteManagerState.pageSize = window.innerWidth <= 820 ? 5 : Math.min(50, Math.max(1, Number(size) || 10)); quoteManagerState.page = 1; refreshQuoteManager(); }
function quoteManagerPage(delta) { const d = quoteManagerState.data || {}; const pages = d.pages || 1; quoteManagerState.page = Math.max(1, Math.min(pages, (d.page || 1) + delta)); refreshQuoteManager(); }
function quoteManagerGoPage(page) { quoteManagerState.page = Math.max(1, Number(page) || 1); refreshQuoteManager(); }
document.addEventListener('keydown', e => { if (e.key === 'Escape' && document.getElementById('quoteManagerOverlay')) closeQuoteManager(); });
window.addEventListener('hashchange', () => { if (document.getElementById('quoteManagerOverlay')) closeQuoteManager(); });
const QUOTE_EXTRA_MAX = 20;
function quoteBaseComm(l) {
  return l.direction === 'buy' ? [] : (l.commission_money || []).filter(x => Number(x.amount || 0) > 0);
}
function quoteBaseCurrencies(l) {
  return Array.from(new Set(quoteBaseComm(l).map(x => String(x.currency || '').toUpperCase()).filter(Boolean)));
}
function quoteMainHasCurrency(l, cur) {
  cur = String(cur || '').toUpperCase();
  return (l.main_money || []).some(x => String(x.currency || '').toUpperCase() === cur && Number(x.amount || 0) > 0);
}
function quoteBaseHasCurrency(l, cur) {
  cur = String(cur || '').toUpperCase();
  return quoteBaseComm(l).some(x => String(x.currency || '').toUpperCase() === cur && Number(x.amount || 0) > 0);
}
function quoteAllowedCurrencies(l) {
  const cap = l.direction === 'sell' ? rebateCapOf(l) : null;
  if (cap) return [cap.currency];
  return Array.from(new Set([...quoteBaseCurrencies(l), 'USDT', 'USD', 'HKD', 'CNY']));
}
function quoteDefaultCurrency(l) {
  const cap = l.direction === 'sell' ? rebateCapOf(l) : null;
  return cap ? cap.currency : (quoteBaseCurrencies(l)[0] || 'USDT');
}
function quoteDefaultMergeTarget(l, cur) {
  cur = String(cur || '').toUpperCase();
  const cap = l.direction === 'sell' ? rebateCapOf(l) : null;
  if (l.rebate_side === 'buy') return 'none';
  if (cap) return quoteMainHasCurrency(l, cur) ? 'main' : 'none';
  if (quoteBaseHasCurrency(l, cur)) return 'original';
  if (quoteMainHasCurrency(l, cur)) return 'main';
  return 'none';
}
function quoteAllowedTargets(l, cur) {
  const out = ['none'];
  if (quoteMainHasCurrency(l, cur)) out.push('main');
  if (quoteBaseHasCurrency(l, cur)) out.push('original');
  return out;
}
function quoteTargetLabel(v) {
  return v === 'main' ? '并入主合同' : v === 'original' ? '并入原单居间' : '独立列示';
}
function quoteMergeTargetSelectHTML(l, cur, selected) {
  const allowed = quoteAllowedTargets(l, cur);
  let chosen = selected && selected !== 'auto' ? selected : quoteDefaultMergeTarget(l, cur);
  if (!allowed.includes(chosen)) chosen = quoteDefaultMergeTarget(l, cur);
  if (!allowed.includes(chosen)) chosen = 'none';
  return allowed.map(v => '<option value="' + v + '"' + (v === chosen ? ' selected' : '') + '>' + quoteTargetLabel(v) + '</option>').join('');
}
function quoteExtraRowHTML(l, row) {
  const allowed = quoteAllowedCurrencies(l);
  let cur = String((row && row.currency) || quoteDefaultCurrency(l)).toUpperCase();
  if (!allowed.includes(cur)) cur = allowed[0] || 'USDT';
  const amountText = row && row.amountText != null ? String(row.amountText) : '';
  const unit = Number(row && row.unit) === 1 ? 1 : 10000;
  const curOpts = allowed.map(c => '<option value="' + esc(c) + '"' + (c === cur ? ' selected' : '') + '>' + esc(c) + '</option>').join('');
  return '<div class="q-extra-item" data-extra-row>' +
    '<div class="q-extra-row">' +
      '<select class="q-extra-currency" aria-label="居间币种" onchange="onQuoteExtraCurrencyChange(this)">' + curOpts + '</select>' +
      '<input class="q-extra-amount" inputmode="decimal" value="' + esc(amountText) + '" placeholder="如 5" oninput="renderQuotePreview()">' +
      '<select class="q-extra-unit" aria-label="金额单位" onchange="renderQuotePreview()"><option value="10000"' + (unit === 10000 ? ' selected' : '') + '>万</option><option value="1"' + (unit === 1 ? ' selected' : '') + '>元</option></select>' +
      '<button type="button" class="q-extra-remove" aria-label="删除这份居间" onclick="removeQuoteExtraRow(this)">' + icon('x', 14) + '</button>' +
    '</div>' +
    '<div class="q-extra-meta"><label>本份去向<select class="q-extra-target" onchange="renderQuotePreview()">' + quoteMergeTargetSelectHTML(l, cur, row && row.mergeTarget) + '</select></label><span>仅同币种可合并，不做折算</span></div>' +
  '</div>';
}
function readQuoteExtraRows() {
  return Array.from(document.querySelectorAll('#q-extra-list .q-extra-item')).map(el => {
    const amountText = (el.querySelector('.q-extra-amount')?.value || '').trim();
    const unit = Number(el.querySelector('.q-extra-unit')?.value || 10000);
    const raw = amountText.replace(/,/g, '');
    const n = raw === '' ? 0 : Number(raw);
    return {
      currency: String(el.querySelector('.q-extra-currency')?.value || '').toUpperCase(),
      amountText, unit,
      amount: Number.isFinite(n) && n >= 0 ? Math.round(n * unit * 100) / 100 : 0,
      valid: raw === '' || (Number.isFinite(n) && n >= 0),
      mergeTarget: el.querySelector('.q-extra-target')?.value || 'auto',
    };
  });
}
function onQuoteExtraCurrencyChange(sel) {
  const l = currentListing; if (!l) return;
  const row = sel.closest('.q-extra-item'); if (!row) return;
  const target = row.querySelector('.q-extra-target');
  if (target) {
    target.innerHTML = quoteMergeTargetSelectHTML(l, sel.value, 'auto');
    delete target.dataset.preferred;
  }
  renderQuotePreview();
}
function addQuoteExtraRow() {
  const l = currentListing; if (!l) return;
  const list = document.getElementById('q-extra-list'); if (!list) return;
  if (list.querySelectorAll('.q-extra-item').length >= QUOTE_EXTRA_MAX) { toast('每份报价最多填写 ' + QUOTE_EXTRA_MAX + ' 份额外居间'); return; }
  const rows = readQuoteExtraRows();
  const last = rows[rows.length - 1];
  const cur = last && quoteAllowedCurrencies(l).includes(last.currency) ? last.currency : quoteDefaultCurrency(l);
  list.insertAdjacentHTML('beforeend', quoteExtraRowHTML(l, { currency: cur, amountText: '', unit: 10000, mergeTarget: 'auto' }));
  renderQuotePreview();
  const items = list.querySelectorAll('.q-extra-item');
  const inp = items[items.length - 1]?.querySelector('.q-extra-amount');
  if (inp) inp.focus();
}
function removeQuoteExtraRow(btn) {
  const row = btn.closest('.q-extra-item'); if (!row) return;
  row.remove();
  renderQuotePreview();
}
function quotePreviewData(l, rows, capMode) {
  const side = l.rebate_side;
  const baseComm = quoteBaseComm(l);
  const cap = l.direction === 'sell' ? rebateCapOf(l) : null;
  const capUnit = l.quantity_unit || '套';
  const extra = (rows || []).filter(r => r.valid && Number(r.amount) > 0).map(r => {
    const cur = String(r.currency || '').toUpperCase();
    let target = String(r.mergeTarget || 'auto');
    if (!['none', 'main', 'original', 'auto'].includes(target)) target = 'auto';
    if (target === 'auto') target = quoteDefaultMergeTarget(l, cur);
    if (target === 'main' && !quoteMainHasCurrency(l, cur)) target = 'none';
    if (target === 'original' && !quoteBaseHasCurrency(l, cur)) target = 'none';
    return { ...r, currency: cur, amount: Math.round(Number(r.amount) * 100) / 100, mergeTarget: target };
  });
  const extraN = extra.length;
  let mainMoney = (l.main_money || []).map(x => ({ ...x }));
  let baseMoney = baseComm.map(x => ({ ...x }));
  let lines = [];
  let sellerAbsorbed = [], buyerExcess = [], mainMergedExtraMoney = [], baseMergedExtra = [], standaloneAbsorbed = [];
  let mainMerged = false, mainAbsorbed = false, allBuyer = false;
  const addGroup = (group, cur, amt) => {
    amt = Math.round(Number(amt || 0) * 100) / 100;
    if (amt <= 0) return;
    cur = String(cur || '').toUpperCase();
    const hit = group.find(x => String(x.currency || '').toUpperCase() === cur);
    if (hit) hit.amount = Math.round((Number(hit.amount || 0) + amt) * 100) / 100;
    else group.push({ currency: cur, amount: amt });
  };
  const addMain = (cur, amt) => { addGroup(mainMoney, cur, amt); addGroup(mainMergedExtraMoney, cur, amt); };
  const addBase = (cur, amt) => { addGroup(baseMoney, cur, amt); addGroup(baseMergedExtra, cur, amt); };
  const extraLabel = i => '本次居间服务合同' + (extraN > 1 ? ' ' + i : '');
  const totalExtra = Math.round(extra.reduce((a, r) => a + Number(r.amount || 0), 0) * 100) / 100;
  const capExceeded = !!(cap && side === 'sell' && totalExtra > Number(cap.amount || 0) + 1e-9);
  const effectiveMode = capExceeded && capMode === 'all_buyer' ? 'all_buyer' : 'split';
  allBuyer = effectiveMode === 'all_buyer';
  if (cap && side === 'sell') {
    if (allBuyer) {
      extra.forEach((r, idx) => {
        addGroup(buyerExcess, r.currency, r.amount);
        lines.push({
          label: extraLabel(idx + 1),
          subtitle: '本次额外居间全部由买家承担 · 卖价可返上限 ' + moneyText([{ currency: cap.currency, amount: cap.amount }]) + '/' + capUnit,
          money: [{ currency: r.currency, amount: r.amount }], kind: 'buyer_excess', side: '买方承担',
        });
      });
    } else {
      let remaining = Number(cap.amount || 0);
      extra.forEach((r, idx) => {
        const absorbed = Math.round(Math.min(r.amount, Math.max(0, remaining)) * 100) / 100;
        remaining = Math.round(Math.max(0, remaining - absorbed) * 100) / 100;
        const excess = Math.round(Math.max(0, r.amount - absorbed) * 100) / 100;
        if (absorbed > 0) {
          addGroup(sellerAbsorbed, r.currency, absorbed);
          if (r.mergeTarget === 'main') {
            addMain(r.currency, absorbed); mainMerged = true;
          } else if (r.mergeTarget === 'original') {
            addBase(r.currency, absorbed);
          } else {
            addGroup(standaloneAbsorbed, r.currency, absorbed);
            lines.push({
              label: extraN === 1 ? '卖价可返 · 额外居间' : extraLabel(idx + 1),
              subtitle: extraN === 1 ? '上限内每' + capUnit + '由卖方承担 · 独立列示' : '上限内卖方承担 · 独立列示',
              money: [{ currency: r.currency, amount: absorbed }], kind: 'seller_cap', side: '卖方承担',
            });
          }
        }
        if (excess > 0) {
          addGroup(buyerExcess, r.currency, excess);
          lines.push({
            label: extraN === 1 ? '超出返点上限 · 买家返' : '超出返点上限 · 买家返 ' + (idx + 1),
            subtitle: '卖价可返上限 ' + moneyText([{ currency: cap.currency, amount: cap.amount }]) + '/' + capUnit + '；超出部分由买方承担',
            money: [{ currency: r.currency, amount: excess }], kind: 'buyer_excess', side: '买方承担',
          });
        }
      });
    }
  } else if (side === 'sell') {
    let mainTargets = 0;
    extra.forEach((r, idx) => {
      if (r.mergeTarget === 'main') { addMain(r.currency, r.amount); mainTargets++; }
      else if (r.mergeTarget === 'original') { addBase(r.currency, r.amount); }
      else {
        lines.push({ label: extraLabel(idx + 1), subtitle: '本次报价对应的独立居间合同', money: [{ currency: r.currency, amount: r.amount }], kind: 'extra', side: '卖方承担' });
      }
    });
    mainAbsorbed = !!(!baseComm.length && extraN > 0 && mainTargets === extraN && !lines.length);
  } else if (side === 'buy') {
    let mainTargets = 0;
    extra.forEach((r, idx) => {
      if (r.mergeTarget === 'main') { addMain(r.currency, r.amount); mainTargets++; }
      else if (r.mergeTarget === 'original') { addBase(r.currency, r.amount); }
      else {
        lines.push({ label: extraLabel(idx + 1), subtitle: '本次报价对应的独立居间合同', money: [{ currency: r.currency, amount: r.amount }], kind: 'extra', side: '买方承担' });
      }
    });
    mainAbsorbed = !!(!baseComm.length && extraN > 0 && mainTargets === extraN && !lines.length);
  }
  if (baseMoney.length) {
    let baseLabel, baseSub, baseSide, baseKind;
    if (side === 'buy') { baseLabel = '原单居间合同'; baseSub = '供需单原有居间安排'; baseSide = '买方承担'; baseKind = 'original'; }
    else if (cap) { baseLabel = '原单居间合同'; baseSub = '供需单原有居间安排'; baseSide = '卖方承担'; baseKind = 'original'; }
    else { baseLabel = '居间合同金额'; baseSub = '居间费用由卖方承担'; baseSide = '卖方承担'; baseKind = 'merged'; }
    if (baseMergedExtra.length) baseSub += ' · 已并入本次额外居间 ' + moneyText(baseMergedExtra);
    else if (baseMoney.length > 1) baseSub += ' · 不同币种分别列示';
    lines.unshift({ label: baseLabel, subtitle: baseSub, money: baseMoney, kind: baseKind, side: baseSide });
  }
  const mainMergedExtra = !!(mainMergedExtraMoney.length && !mainMerged);
  const expressionParts = [];
  if (mainMoney.length) expressionParts.push(moneyText(mainMoney));
  lines.forEach(x => expressionParts.push(moneyText(x.money || [])));
  const totalMoney = sumMoneyParts([mainMoney, ...lines.map(x => x.money || [])]);
  return {
    side, baseComm, extra, lines, mainMoney, cap, capUnit,
    mainMerged, mainMergedExtra, mainMergedExtraMoney, mainAbsorbed, allBuyer,
    capExceeded, capMode: effectiveMode, sellerAbsorbed, buyerExcess, baseMergedExtra, standaloneAbsorbed,
    totalMoney, expression: expressionParts.join(' + ') || '—',
  };
}
function renderQuotePreview() {
  const l = currentListing; if (!l) return;
  const box = document.getElementById('quotePreview'); if (!box) return;
  const cap = l.direction === 'sell' ? rebateCapOf(l) : null;
  const capUnit = l.quantity_unit || '套';
  let rawRows = readQuoteExtraRows();
  const totalExtra = rawRows.reduce((a, r) => a + (r.valid ? Number(r.amount || 0) : 0), 0);
  const over = !!(cap && totalExtra > Number(cap.amount || 0) + 1e-9);
  const choice = document.getElementById('q-cap-choice');
  if (choice) choice.hidden = !over;
  const radios = Array.from(document.querySelectorAll('input[name="q-cap-mode"]'));
  const selected = (radios.find(r => r.checked) || {}).value || 'split';
  const capMode = over ? selected : 'split';
  const targets = Array.from(document.querySelectorAll('#q-extra-list .q-extra-target'));
  if (over && capMode === 'all_buyer') {
    targets.forEach(sel => {
      if (sel.value !== 'none') { sel.dataset.preferred = sel.value; sel.value = 'none'; }
      sel.disabled = true;
    });
  } else {
    targets.forEach(sel => {
      sel.disabled = false;
      if (sel.dataset.preferred) {
        const prev = sel.dataset.preferred; delete sel.dataset.preferred;
        if (Array.from(sel.options).some(o => o.value === prev)) sel.value = prev;
      }
    });
  }
  rawRows = readQuoteExtraRows();
  const d = quotePreviewData(l, rawRows, capMode);
  const capText = d.cap ? moneyText([{ currency: d.cap.currency, amount: d.cap.amount }]) : '';
  let sideLabel = '居间费承担方待确认';
  if (d.side === 'buy') sideLabel = '买返 · 居间合同分别列明';
  else if (d.side === 'sell') {
    if (d.cap) sideLabel = d.allBuyer ? '卖价可返 · 全部买家返' : '卖价可返 · 上限 ' + capText + '/' + capUnit;
    else sideLabel = d.baseComm.length ? '卖返 · 主合同不变，按份合并/分币种' : '卖返 · 按份合并或并入主合同';
  }
  if (d.side !== 'buy' && d.side !== 'sell') {
    box.innerHTML = '<div class="quote-warning">当前供需单的居间费承担方为「待确认 / 无居间」，请先在编辑页确认买返或卖返，再生成客户报价。</div>';
    return;
  }
  const mainChipLabel = d.mainMerged ? '主合同（含卖价可返）' : d.mainMergedExtra ? '主合同（已含额外居间）' : d.mainAbsorbed ? '主合同（一价合同）' : '主合同';
  const previewChips = [
    ...(d.mainMoney.length ? ['<span class="q-chip">' + mainChipLabel + ' ' + esc(moneyText(d.mainMoney)) + '</span>'] : []),
    ...d.lines.map(x => '<span class="q-chip' + ((x.kind === 'extra' || x.kind === 'buyer_excess') ? ' add' : (x.kind === 'merged' || x.kind === 'seller_cap') ? ' merged' : '') + '">' + esc(x.label) + ' ' + esc(moneyText(x.money)) + '</span>'),
  ].reduce((a, x) => a ? a + '<i>+</i>' + x : x, '');
  const totalText = moneyText(d.totalMoney) + (l.price_basis === 'unit' ? ' / ' + capUnit : '');
  let html = '<div class="q-preview-head"><b>客户将看到的对外总金额</b><span>' + esc(sideLabel) + '</span></div>' +
    '<div class="q-preview-total"><span>对外总金额' + (l.price_basis === 'unit' ? '（每' + esc(capUnit) + '）' : '') + '</span><b>' + esc(totalText) + '</b></div>' +
    '<div class="q-preview-sub">金额构成</div>' +
    '<div class="q-preview-formula">' + previewChips + '</div>';
  if (d.cap && d.side === 'sell') {
    if (!d.extra.length) html += '<div class="quote-warning subtle">本单卖价可返上限 ' + esc(capText) + '/' + esc(capUnit) + '；本次未填额外居间，按原主合同金额生成。</div>';
    else if (d.allBuyer) {
      html += '<div class="q-preview-rule sell"><b>全部买家返</b> 卖价可返上限 ' + esc(capText) + '/' + esc(capUnit) + '；本次添加的额外居间 ' + esc(moneyText(d.extra)) + '/' + esc(capUnit) + ' 全部由买家承担，不并入主合同或原单居间。</div>';
    } else {
      const bits = [];
      if (d.mainMergedExtraMoney.length) bits.push('并入主合同 ' + moneyText(d.mainMergedExtraMoney));
      if (d.baseMergedExtra.length) bits.push('并入原单居间 ' + moneyText(d.baseMergedExtra));
      if (d.standaloneAbsorbed.length) bits.push('独立列示 ' + moneyText(d.standaloneAbsorbed));
      let rule = '<b>卖价可返</b> 上限 ' + esc(capText) + '/' + esc(capUnit) + '。本次额外居间 ' + esc(moneyText(d.extra)) + '/' + esc(capUnit) + '：';
      if (d.sellerAbsorbed.length) rule += esc(bits.length ? bits.join('、') + '（卖方承担）' : '上限内 ' + moneyText(d.sellerAbsorbed) + '/' + capUnit + '（卖方承担）');
      if (d.buyerExcess.length) rule += (d.sellerAbsorbed.length ? '；' : '') + '超出上限的 ' + esc(moneyText(d.buyerExcess)) + '/' + esc(capUnit) + ' 由买家承担（买家返）';
      else if (d.sellerAbsorbed.length) rule += '；未超出上限，无买家返';
      html += '<div class="q-preview-rule sell">' + rule + '。</div>';
    }
  } else if (!d.extra.length) html += '<div class="quote-warning subtle">本次没有填写额外居间，将按原单金额生成。</div>';
  else if (d.side === 'buy') html += '<div class="q-preview-rule buy"><b>买返</b> 多份额外居间按每份所选去向处理：独立列示、并入主合同或并入原单居间；仅同币种可合并，总金额不变、不折算。</div>';
  else if (d.side === 'sell') html += '<div class="q-preview-rule sell"><b>卖返</b> 每份额外居间按所选去向处理：独立列示、并入主合同或并入原单居间；仅同币种可合并，客户看到合并后的金额。</div>';
  box.innerHTML = html;
}
function openQuoteModal(cloneId) {
  const l = currentListing; if (!l) return;
  const clone = cloneId ? (l.quotes || []).find(x => Number(x.id) === Number(cloneId)) : null;
  const cap = l.direction === 'sell' ? rebateCapOf(l) : null;
  const side = l.rebate_side;
  const canQuote = side === 'buy' || side === 'sell';
  const cloneExtras = clone && Array.isArray(clone.extra_commission_money) ? clone.extra_commission_money : [];
  let initialRows = cloneExtras.filter(x => Number(x && x.amount || 0) > 0).map(x => {
    const amt = Number(x.amount || 0);
    let unit = 10000, amountText = '';
    if (Math.abs(amt % 10000) < 1e-9) { unit = 10000; amountText = String(Number((amt / 10000).toFixed(4))); }
    else { unit = 1; amountText = String(amt); }
    return { currency: String(x.currency || quoteDefaultCurrency(l)).toUpperCase(), amountText, unit, mergeTarget: x.merge_target || x.mergeTarget || 'auto' };
  });
  if (!initialRows.length) initialRows = [{ currency: quoteDefaultCurrency(l), amountText: '', unit: 10000, mergeTarget: 'auto' }];
  const initialCapMode = clone && clone.pricing && clone.pricing.cap_over_mode === 'all_buyer' ? 'all_buyer' : 'split';
  const capText = cap ? moneyText([{ currency: cap.currency, amount: cap.amount }]) + '/' + (l.quantity_unit || '套') : '';
  const baseSummary = l.direction === 'buy'
    ? '<div><span>主合同</span><b>' + esc(moneyText(l.main_money)) + '</b></div><div><span>返点偏好</span><b>' + esc(REBATE_LABEL[l.rebate_side] || '待确认') + '</b></div>'
    : (cap
      ? '<div><span>主合同</span><b>' + esc(moneyText(l.main_money)) + '</b></div><div><span>卖价可返上限</span><b>' + esc(capText) + '</b></div><div><span>居间承担方</span><b>' + esc(REBATE_LABEL[l.rebate_side] || '待确认') + '</b></div>'
      : '<div><span>主合同</span><b>' + esc(moneyText(l.main_money)) + '</b></div><div><span>原单居间</span><b>' + esc(moneyText(l.commission_money)) + '</b></div><div><span>居间承担方</span><b>' + esc(REBATE_LABEL[l.rebate_side] || '待确认') + '</b></div>');
  const quoteHint = cap
    ? '<div class="quote-hint">卖价可返上限 ' + esc(capText) + '：按每' + esc(l.quantity_unit || '套') + '合计所有额外居间。上限内按每份所选去向处理（并入主合同、并入原单居间或独立列示，前提币种相同）；超出上限部分默认买家承担，超过时可在下方选择全部买家返。不同币种不折算。</div>'
    : (side === 'sell'
      ? '<div class="quote-hint">卖返：每份额外居间可选独立列示、并入主合同或并入原单居间；只有同币种可合并，不做折算。客户看到合并后的金额。</div>'
      : '<div class="quote-hint">买返：每份额外居间可选独立列示、并入主合同（仅同币种）或并入原单居间（仅原单有同币种居间）。不合并时 H5/PDF 按份分别列明；不做折算。</div>');
  const html = '<button class="modal-close" onclick="closeModal()" aria-label="关闭">' + icon('x', 18) + '</button>' +
    '<h3>' + (clone ? '用此配置新建报价' : '生成客户报价') + '</h3>' +
    '<div class="ms">' + esc(l.code) + ' · ' + esc(modelTitle(l)) + '　内部人员：' + esc((state.user || {}).display_name || '') + '</div>' +
    '<div class="quote-base-summary">' + baseSummary + '</div>' +
    '<div class="quote-form-grid one"><label>报价对象 / 买家备注（仅内部可见）<input id="q-buyer" maxlength="80" value="' + esc(clone ? (clone.buyer_label || '') : '') + '" placeholder="如：客户A · 张总"></label></div>' +
    '<div class="quote-extra-section">' +
      '<div class="quote-extra-header"><span>额外居间（可多份，最多 ' + QUOTE_EXTRA_MAX + ' 份）</span><small>每份独立选择去向，仅同币种可合并</small></div>' +
      '<div id="q-extra-list" class="q-extra-list">' + initialRows.map(r => quoteExtraRowHTML(l, r)).join('') + '</div>' +
      '<button type="button" class="btn btn-sm q-add-extra" id="q-add-extra" onclick="addQuoteExtraRow()">＋ 添加一份居间</button>' +
    '</div>' +
    '<div id="q-cap-choice" class="q-cap-choice" hidden>' +
      '<div class="q-cap-title">本次额外居间已超过卖价可返上限，请选择处理方式</div>' +
      '<label><input type="radio" name="q-cap-mode" value="split"' + (initialCapMode === 'split' ? ' checked' : '') + ' onchange="renderQuotePreview()"><span>按上限分摊<small>上限内按每份所选去向处理（卖方承担），超出部分买家返</small></span></label>' +
      '<label><input type="radio" name="q-cap-mode" value="all_buyer"' + (initialCapMode === 'all_buyer' ? ' checked' : '') + ' onchange="renderQuotePreview()"><span>全部买家返<small>本次添加的全部额外居间由买家承担，不能并入主合同或原单居间</small></span></label>' +
    '</div>' +
    '<div id="quotePreview" class="quote-preview"></div>' +
    quoteHint +
    '<label class="switch-row quote-switch">' + '<input id="q-allow" type="checkbox"' + (clone && clone.allow_download ? ' checked' : '') + '>' + '<span class="quote-switch-copy"><b>允许访客预览 / 下载附件</b><span class="sr-sub">默认关闭；开启后客户 H5 才能预览、下载附件，PDF 也会显示下载入口</span></span></label>' +
    '<div class="modal-row"><label>链接有效期</label><select id="q-days"><option value="7">7 天</option><option value="30">30 天</option><option value="1">1 天</option><option value="0">不自动过期</option></select></div>' +
    '<div class="quote-hint">每份报价会保存独立价格快照和 token；之后修改供需单不会改变这份报价。改价请用此配置新建报价，旧链接不会串价。</div>' +
    '<div class="modal-actions"><button class="btn" onclick="closeModal()">取消</button><button class="btn btn-lime" id="quoteCreateBtn" onclick="saveQuote()"' + (canQuote ? '' : ' disabled') + '>' + (clone ? '生成新报价 H5 + PDF' : '生成客户 H5 + PDF') + '</button></div>';
  openModal(html);
  renderQuotePreview();
}
async function saveQuote() {
  const l = currentListing; if (!l) return;
  const side = l.rebate_side;
  if (side !== 'buy' && side !== 'sell') { toast('请先确认居间费承担方（买返或卖返）'); return; }
  const cap = l.direction === 'sell' ? rebateCapOf(l) : null;
  const rows = readQuoteExtraRows();
  const extra = [];
  for (let i = 0; i < rows.length; i++) {
    const r = rows[i];
    if (r.amountText === '') continue;
    if (!r.valid) { toast('第' + (i + 1) + '份额外居间金额格式不正确'); return; }
    if (r.amount === 0) continue;
    if (r.amount < 0.01) { toast('第' + (i + 1) + '份额外居间金额过小'); return; }
    let target = String(r.mergeTarget || 'auto');
    if (target === 'auto') target = quoteDefaultMergeTarget(l, r.currency);
    if (target === 'main' && !quoteMainHasCurrency(l, r.currency)) { toast('第' + (i + 1) + '份居间币种与主合同不同，不能并入主合同'); return; }
    if (target === 'original' && !quoteBaseHasCurrency(l, r.currency)) { toast('第' + (i + 1) + '份居间没有同币种原单居间，不能并入原单居间'); return; }
    extra.push({ currency: r.currency, amount: Math.round(r.amount * 100) / 100, merge_target: target });
  }
  if (extra.length > QUOTE_EXTRA_MAX) { toast('每份报价最多填写 ' + QUOTE_EXTRA_MAX + ' 份额外居间'); return; }
  if (cap && extra.some(x => x.currency !== cap.currency)) { toast('该供需单卖价可返上限币种为 ' + cap.currency + '，额外居间请选择 ' + cap.currency + '，不同币种不折算'); return; }
  const totalExtra = extra.reduce((a, x) => a + Number(x.amount || 0), 0);
  const over = !!(cap && totalExtra > Number(cap.amount || 0) + 1e-9);
  let capMode = 'split';
  if (over) {
    const checked = document.querySelector('input[name="q-cap-mode"]:checked');
    capMode = checked ? checked.value : 'split';
  }
  if (capMode === 'all_buyer') extra.forEach(x => { x.merge_target = 'none'; });
  const buyer_label = document.getElementById('q-buyer').value.trim();
  const body = {
    buyer_label,
    allow_download: !!document.getElementById('q-allow').checked,
    expires_days: Number(document.getElementById('q-days').value || 7),
    extra_commission_money: extra,
    cap_over_mode: capMode,
  };
  const btn = document.getElementById('quoteCreateBtn'); if (btn) btn.disabled = true;
  try {
    const r = await api('/api/listings/' + l.id + '/quotes', jsonBody('POST', body));
    const created = r.share || {};
    closeModal(); toast('客户报价已生成，正在打开完整报价管理');
    await showDetail(l.id);
    openQuoteManager({ newQuote: { id: created.id, buyer: created.buyer_label || buyer_label || '未填写报价对象', creator: created.sharer_name || quoteUserName() } });
    window._lastQuote = r.share;
  } catch (e) { if (e.message !== 'unauth') toast(e.message); if (btn) btn.disabled = false; }
}
function openQuoteSettings(qid) {
  const l = currentListing; if (!l) return;
  const q = (l.quotes || []).find(x => Number(x.id) === Number(qid)); if (!q) return;
  if (!canManageQuote(q)) { toast('只有报价生成人或超级管理员可修改这份报价'); return; }
  openModal('<button class="modal-close" onclick="closeModal()" aria-label="关闭">' + icon('x', 18) + '</button>' +
    '<h3>客户报价设置</h3><div class="ms">' + esc(l.code) + ' · ' + esc(q.buyer_label || '未填写报价对象') + ' · 追溯码 ' + esc(q.trace_code || '') + '</div>' +
    '<div class="quote-locked-summary"><b>' + esc(q.formula_text || '') + '</b><span>价格、额外居间与合同拆分已锁定，不能修改；改价请用此配置新建报价。</span></div>' +
    '<label class="quote-settings-label">报价对象 / 买家备注（仅内部可见）<input id="qs-buyer" maxlength="80" value="' + esc(q.buyer_label || '') + '"></label>' +
    '<label class="switch-row quote-switch">' + '<input id="qs-allow" type="checkbox"' + (q.allow_download ? ' checked' : '') + '>' + '<span class="quote-switch-copy"><b>允许访客预览 / 下载附件</b><span class="sr-sub">默认关闭；开启后当前报价的 H5 才会显示预览、下载入口</span></span></label>' +
    '<div class="modal-row"><label>重新设置有效期</label><select id="qs-days"><option value="">保持当前到期时间</option><option value="7">从现在起 7 天</option><option value="30">从现在起 30 天</option><option value="1">从现在起 1 天</option><option value="0">不自动过期</option></select></div>' +
    '<div class="modal-actions">' + (quoteStatusLabel(q) === '有效' ? '<button class="btn danger" onclick="revokeQuote(' + Number(qid) + ')">撤销此报价</button>' : '') + '<button class="btn" onclick="closeModal()">取消</button><button class="btn btn-lime" id="quoteSettingsBtn" onclick="saveQuoteSettings(' + Number(qid) + ')">保存设置</button></div>');
}
async function saveQuoteSettings(qid) {
  const body = {
    buyer_label: document.getElementById('qs-buyer').value.trim(),
    allow_download: !!document.getElementById('qs-allow').checked,
  };
  const days = document.getElementById('qs-days').value;
  if (days !== '') body.expires_days = Number(days);
  const btn = document.getElementById('quoteSettingsBtn'); if (btn) btn.disabled = true;
  try {
    await api('/api/quotes/' + Number(qid), jsonBody('PATCH', body));
    closeModal(); toast('客户报价设置已保存'); await showDetail(currentListing.id);
    if (document.getElementById('quoteManagerOverlay')) refreshQuoteManager();
  } catch (e) { if (e.message !== 'unauth') toast(e.message); if (btn) btn.disabled = false; }
}
async function revokeQuote(qid) {
  const q = (currentListing && (currentListing.quotes || []).find(x => Number(x.id) === Number(qid))) || null;
  if (!canRevokeQuote(q)) { toast('只有报价生成人、管理员或超级管理员可撤销这份报价'); return; }
  if (!confirm('撤销后，这份报价对应的 H5 链接和二维码立即失效，且不能恢复。确定撤销吗？')) return;
  try {
    await api('/api/quotes/' + Number(qid), jsonBody('PATCH', { revoked: true }));
    toast('报价已撤销；已发出的 PDF 无法远程收回，追溯记录保留');
    closeModal();
    await showDetail(currentListing.id);
    if (document.getElementById('quoteManagerOverlay')) refreshQuoteManager();
  } catch (e) { if (e.message !== 'unauth') toast(e.message); }
}

function openShareModal() {
  const l = currentListing; if (!l) return;
  const s = l.share || { allow_download: false, hide_commission_amount: false, hide_rebate_amount: false, show_rebate_side: true };
  const ck = (id, on) => id === 'allow' ? ('<input id="sh-' + id + '" type="checkbox"' + (on ? ' checked' : '') + '>') : ('<input id="sh-' + id + '" type="checkbox"' + (on ? ' checked' : '') + '>');
  const html = '<button class="modal-close" onclick="closeModal()" aria-label="关闭">' + icon('x', 18) + '</button>' +
    '<h3>历史分享链接设置</h3><div class="ms">' + esc(l.code) + ' · ' + esc(modelTitle(l)) + '　这是旧版单条分享链接；需要不同客户不同价格，请关闭后在「分享与客户报价」中生成。</div>' +
    '<div class="share-watermark-note"><b>责任水印（不可关闭）</b><span>分享人：' + esc((state.user || {}).display_name || '') + '</span><span>同一供需由不同账号分享时，各自生成带本人追溯码的独立链接；H5 与 PDF 水印仅显示姓名和追溯码，不带手机号。</span></div>' +
    '<label class="switch-row">' + ck('allow', !!s.allow_download) + '允许访客下载附件 / 合同模板<span class="sr-sub">开启后 H5 可直接下载原件</span></label>' +
    (l.direction === 'buy' ? '' : '<label class="switch-row">' + ck('comm', !s.hide_commission_amount) + '显示原单居间合同金额<span class="sr-sub">仅历史链接设置</span></label>') +
    '<label class="switch-row">' + ck('side', !!s.show_rebate_side) + '显示居间费承担方（买返 / 卖返）<span class="sr-sub">默认显示</span></label>' +
    '<div class="modal-row"><label>链接有效期</label><select id="sh-days"><option value="7">7 天</option><option value="1">1 天</option><option value="30">30 天</option><option value="0">不自动过期</option></select></div>' +
    '<button class="output-link" id="sh-output" style="display:block;text-align:left;cursor:pointer" onclick="copyShareOut()">' + (s.token ? '点击复制分享链接' : '尚未生成，点击下方按钮生成') + '</button>' +
    '<div id="sh-qrwrap" style="margin-top:10px;display:flex;align-items:center;gap:10px"><img id="sh-qr" alt="分享二维码" style="width:84px;height:84px;border:1px solid #dce5dd;border-radius:8px' + (s.token && !s.revoked ? '' : ';display:none') + '"' + (s.token && !s.revoked ? ' src="/api/listings/' + l.id + '/share/qr.png"' : '') + '><div id="sh-qrnote" style="font-size:9.5px;color:var(--muted);line-height:1.7">' + (s.token && !s.revoked ? '微信扫码打开当前 H5 分享页' : '保存后生成分享链接与二维码') + '</div></div>' +
    '<div class="modal-actions">' + (s.token && !s.revoked ? '<button class="btn danger" onclick="revokeShare()">撤销此链接</button>' : '') + '<button class="btn" onclick="closeModal()">关闭</button><button class="btn btn-lime" id="sh-save" onclick="saveShare()">生成 / 保存并复制链接</button></div>';
  openModal(html);
  const days = document.getElementById('sh-days'); if (days) days.value = '7';
  window._currentShareToken = s.token || '';
  if (s.token) document.getElementById('sh-output').dataset.url = location.origin + '/s/' + s.token;
}

async function saveShare() {
  const l = currentListing; if (!l) return;
  const get = id => !!document.getElementById('sh-' + id).checked;
  const body = {
    allow_download: get('allow'), hide_commission_amount: l.direction === 'buy' ? true : !get('comm'), hide_rebate_amount: true, show_rebate_side: get('side'),
    expires_days: Number(document.getElementById('sh-days').value || 7), revoked: false,
  };
  try {
    const r = await api('/api/listings/' + l.id + '/share', jsonBody('POST', body));
    l.share = r.share; window._currentShareToken = r.share.token;
    const out = document.getElementById('sh-output');
    out.dataset.url = location.origin + '/s/' + r.share.token;
    out.textContent = location.origin + '/s/' + r.share.token;
    const qr = document.getElementById('sh-qr');
    if (qr) { qr.src = '/api/listings/' + l.id + '/share/qr.png?t=' + Date.now(); qr.style.display = 'block'; }
    const qn = document.getElementById('sh-qrnote'); if (qn) qn.textContent = '微信扫码打开当前 H5 分享页';
    const tr = document.querySelector('.share-trace-note'); if (tr) tr.innerHTML = '本链接追溯码 <b>' + esc(r.share.trace_code || '') + '</b> · 分享人 ' + esc(r.share.sharer_name || '');
    try { await copyText(out.textContent); toast('分享链接已复制，可直接发到微信'); } catch (e) { toast('分享已生成，请点击链接复制'); }
  } catch (e) { if (e.message !== 'unauth') toast(e.message); }
}
async function copyShareOut() {
  const out = document.getElementById('sh-output');
  if (out.dataset.url) { try { await copyText(out.dataset.url); toast('链接已复制'); } catch(e) { toast('复制失败，请长按复制'); } }
  else toast('请先点击「生成 / 保存并复制链接」');
}
async function revokeShare() {
  const l = currentListing; if (!l) return;
  if (!confirm('撤销后，已发出的 H5 链接和二维码将立即失效。确定撤销吗？')) return;
  try {
    const r = await api('/api/listings/' + l.id + '/share', jsonBody('POST', { revoked: true }));
    l.share = r.share; closeModal(); toast('分享链接已撤销'); showDetail(l.id);
  } catch (e) { if (e.message !== 'unauth') toast(e.message); }
}
function openPdfModal(lid) {
  openModal('<button class="modal-close" onclick="closeModal()">' + icon('x', 18) + '</button><h3>导出 PDF</h3><div class="ms">对外客户 PDF 请在「分享与客户报价」中生成，这样才会带上本次额外居间、买家独立链接与报价快照；这里只导出内部留档版。</div>' +
    '<div class="modal-row"><button class="btn btn-dark" onclick="downloadPdfWithProgress(' + lid + ',\'internal\')">' + icon('download', 14) + ' 下载内部完整版 PDF</button>' +
    '<button class="btn btn-lime" onclick="closeModal();openQuoteModal()">' + icon('share', 14) + ' 去生成客户报价</button></div>' +
    '<div style="margin-top:12px;font-size:10px;color:var(--muted);line-height:1.7">内部完整版用于留档，含原始消息与原单居间金额，不包含任何人的客户额外居间；客户 H5/PDF 一律从报价台账生成。</div>');
}

let pdfDownloadInFlight = false;
function pdfFilenameFromResponse(res, fallback) {
  const cd = res.headers.get('Content-Disposition') || '';
  let m = cd.match(/filename\*=UTF-8''([^;]+)/i);
  if (m) { try { return decodeURIComponent(m[1].replace(/^"|"$/g, '')); } catch (e) {} }
  m = cd.match(/filename="?([^";]+)"?/i);
  if (m) { try { return decodeURIComponent(m[1]); } catch (e) { return m[1]; } }
  return fallback;
}
function pdfProgressHTML(name, label) {
  return '<div class="pdf-progress" role="status" aria-live="polite">' +
    '<div class="pdf-progress-icon">' + icon('fileText', 26) + '</div>' +
    '<div class="pdf-progress-file">' + esc(name) + '</div>' +
    '<div class="pdf-progress-variant">' + esc(label) + ' · 导出完成后会自动保存</div>' +
    '<div class="pdf-progress-head"><span id="pdf-progress-phase">正在生成 PDF…</span><span id="pdf-progress-percent" hidden>0%</span></div>' +
    '<div class="pdf-progress-track" id="pdf-progress-track" role="progressbar" aria-label="PDF 导出进度" aria-valuemin="0" aria-valuemax="100"><div class="pdf-progress-fill" id="pdf-progress-fill"></div></div>' +
    '<div class="pdf-progress-meta"><span id="pdf-progress-bytes">正在等待服务器排版返回 PDF…</span><span id="pdf-progress-side"></span></div>' +
    '<div class="pdf-progress-hint">进度按服务器实际返回的 PDF 字节计算。导出期间请保持此窗口打开。</div>' +
  '</div>';
}
function setPdfProgress(received, total, speed, phase) {
  const phaseEl = document.getElementById('pdf-progress-phase');
  if (!phaseEl) return;
  const pctEl = document.getElementById('pdf-progress-percent');
  const track = document.getElementById('pdf-progress-track');
  const fill = document.getElementById('pdf-progress-fill');
  const bytesEl = document.getElementById('pdf-progress-bytes');
  const sideEl = document.getElementById('pdf-progress-side');
  phaseEl.textContent = phase || '正在下载 PDF…';
  if (total > 0) {
    const fraction = Math.min(1, Math.max(0, received / total));
    const pct = Math.min(100, Math.floor(fraction * 100));
    pctEl.hidden = false; pctEl.textContent = pct + '%';
    fill.style.width = (fraction * 100).toFixed(1) + '%';
    track.setAttribute('aria-valuenow', String(pct));
    bytesEl.textContent = fileSize(received) + ' / ' + fileSize(total);
    sideEl.textContent = speed > 0 ? '实际速度 ' + fileSize(Math.round(speed)) + '/s' : '';
  } else {
    pctEl.hidden = true; track.removeAttribute('aria-valuenow');
    bytesEl.textContent = '正在等待服务器排版返回 PDF…'; sideEl.textContent = '';
  }
}
async function downloadPdfWithProgress(lid, variant) {
  if (pdfDownloadInFlight) return;
  pdfDownloadInFlight = true;
  const internal = variant === 'internal';
  const label = internal ? '内部完整版' : '对外脱敏版';
  const fallbackName = ((currentListing && currentListing.id === lid && currentListing.code) || 'BidMart') + '-' + label + '.pdf';
  const root = document.getElementById('modal-root');
  if (root) root.innerHTML = '<div class="modal-backdrop"><div class="modal pdf-progress-modal" role="dialog" aria-modal="true" aria-labelledby="pdf-progress-title">' +
    '<h3 id="pdf-progress-title">正在导出 PDF</h3>' + pdfProgressHTML(fallbackName, label) + '</div></div>';
  try {
    const res = await fetch('/api/listings/' + lid + '/pdf?variant=' + (internal ? 'internal' : 'external'), { credentials: 'same-origin', cache: 'no-store' });
    if (res.status === 401) { state.user = null; showLogin(); return; }
    if (!res.ok) {
      let msg = 'PDF 导出失败（' + res.status + '）';
      try { const data = await res.json(); if (data && data.error) msg = data.error; } catch (e) {}
      throw new Error(msg);
    }
    const filename = pdfFilenameFromResponse(res, fallbackName);
    const total = Number(res.headers.get('Content-Length') || 0);
    const started = performance.now();
    let received = 0;
    let blob;
    if (res.body && res.body.getReader) {
      const reader = res.body.getReader();
      const chunks = [];
      setPdfProgress(0, total, 0, '正在下载 PDF…');
      while (true) {
        const part = await reader.read();
        if (part.done) break;
        chunks.push(part.value); received += part.value.length;
        const seconds = (performance.now() - started) / 1000;
        setPdfProgress(received, total, seconds > 0 ? received / seconds : 0, '正在下载 PDF…');
      }
      blob = new Blob(chunks, { type: 'application/pdf' });
    } else {
      setPdfProgress(0, total, 0, '正在下载 PDF…');
      blob = await res.blob(); received = blob.size;
    }
    if (total > 0) setPdfProgress(total, total, received / Math.max(0.001, (performance.now() - started) / 1000), '正在保存 PDF…');
    await new Promise(resolve => requestAnimationFrame(resolve));
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a'); a.href = url; a.download = filename; document.body.appendChild(a); a.click(); a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 15000);
    closeModal();
    toast('PDF 已导出：' + filename, 3200);
  } catch (e) {
    closeModal();
    toast(e && e.message ? e.message : 'PDF 导出失败，请稍后重试');
  } finally { pdfDownloadInFlight = false; }
}

/* ------------------------------------------------------------------ */
/* Intake                                                              */
/* ------------------------------------------------------------------ */
let intakeState = { parsed: null, editId: null, files: [], configFile: null };
function moneyInputChunk(n) {
  n = Number(n || 0);
  const abs = Math.abs(n);
  if (abs >= 1e8) return String(Math.round(n / 1e8 * 100) / 100) + '亿';
  if (abs >= 1e4) return String(Math.round(n / 1e4 * 100) / 100) + '万';
  return String(Math.round(n * 100) / 100);
}
function moneyInputText(parts) {
  return (parts && parts.length) ? parts.map(c => (c.currency || '') + ' ' + moneyInputChunk(c.amount)).join(' + ') : '';
}
function flowInputText(steps) { return (steps || []).map(s => typeof s === 'string' ? s : (s.title || '')).filter(Boolean).join('\n'); }
function autoGrowTextarea(el) {
  if (!el) return;
  el.style.height = 'auto';
  const cs = getComputedStyle(el);
  const minHeight = parseFloat(cs.minHeight) || 0;
  const borderY = (parseFloat(cs.borderTopWidth) || 0) + (parseFloat(cs.borderBottomWidth) || 0);
  el.style.height = Math.max(minHeight, el.scrollHeight + borderY) + 'px';
}
function bindAutoGrowTextareas(root) {
  if (!root) return;
  root.querySelectorAll('textarea.auto-grow').forEach(el => {
    el.addEventListener('input', () => autoGrowTextarea(el));
    autoGrowTextarea(el);
  });
}
window.addEventListener('resize', () => {
  clearTimeout(window.__autoGrowTimer);
  window.__autoGrowTimer = setTimeout(() => document.querySelectorAll('textarea.auto-grow').forEach(autoGrowTextarea), 80);
});

function intakeResultHTML(parsed, editId) {
  const v = x => esc(x == null ? '' : x);
  const num = x => x == null ? '' : esc(String(x));
  const sel = (cur, val) => cur === val ? ' selected' : '';
  const cat = parsed.gpu_category || '';
  const modelOpts = state.models.map(m => '<option value="' + v(m.name) + '"' + sel(parsed.gpu_model, m.name) + '>' + v(m.name) + '</option>').join('');
  const missingModelOpt = parsed.gpu_model && !state.models.some(m => m.name === parsed.gpu_model) ? '<option selected>' + v(parsed.gpu_model) + '</option>' : '';
  const warnings = parsed.warnings || [];
  const warnHtml = warnings.length ? '<div class="parse-warn"><b>请确认以下 ' + warnings.length + ' 项</b><ul>' + warnings.map(w => '<li>' + esc(w) + '</li>').join('') + '</ul></div>' : '<div class="parse-warn" style="background:#f7fbe9;border-color:#dce8bc;color:#4c651b"><b>自动识别完成</b>请确认字段后生成供需单；原文始终保留，系统只提供识别建议。</div>';
  const statusDefault = editId ? (parsed.status || 'active') : 'pending';
  const saleNotes = parsed.sale_notes || [];
  const supplyType = parsed.direction === 'sell' && parsed.supply_type === 'futures' ? 'futures' : 'spot';
  const productForm = parsed.product_form || '';
  const isModule = productForm === '模组';
  const parsedCap = (Array.isArray(parsed.rebate_cap_money) ? parsed.rebate_cap_money : []).find(x => Number(x && x.amount || 0) > 0) || null;
  let capUnit = 10000, capVal = '';
  if (parsedCap) {
    const capAmt = Number(parsedCap.amount || 0);
    if (Math.abs(capAmt % 10000) < 1e-9) capUnit = 10000; else capUnit = 1;
    capVal = capUnit === 10000 ? String(Number((capAmt / 10000).toFixed(4))) : String(capAmt);
  }
  const capCur = (parsedCap && String(parsedCap.currency || '').toUpperCase()) || 'USD';
  const capCurOpts = ['CNY', 'HKD', 'USD', 'USDT'].map(c => '<option value="' + c + '"' + (c === capCur ? ' selected' : '') + '>' + c + '</option>').join('');
  const goodsTagsText = (Array.isArray(parsed.goods_tags) ? parsed.goods_tags : []).join('，');
  return '<form id="intakeForm" onsubmit="return false"><div class="panel-title" style="margin-bottom:2px">AI 解析结果 <span class="meta">' + (editId ? '正在编辑 ' + esc(parsed.code || '') : '确认后生成独立编号') + '</span></div>' +
    '<div style="font-size:10px;color:var(--muted);margin-bottom:7px">可直接修改任意字段；金额支持多币种，如 <code>CNY 2370万</code> 或 <code>USD 150万 + USDT 20万</code>。</div>' + warnHtml +
    '<div class="form-section"><div class="form-section-title">① 基础信息</div><div class="form-grid three">' +
    '<div class="form-field"><label>供需方向</label><select id="f-direction" onchange="toggleSaleNotesSection(this.value)"><option value="sell"' + sel(parsed.direction, 'sell') + '>出售 / 供给</option><option value="buy"' + sel(parsed.direction, 'buy') + '>采购 / 需求</option></select></div>' +
    '<div class="form-field"><label>状态</label><select id="f-status"><option value="pending"' + sel(statusDefault, 'pending') + '>待确认</option><option value="active"' + sel(statusDefault, 'active') + '>有效</option><option value="matching"' + sel(statusDefault, 'matching') + '>匹配中</option><option value="locked"' + sel(statusDefault, 'locked') + '>已锁定</option></select></div>' +
    '<div class="form-field"><label>标题</label><input id="f-title" value="' + v(parsed.title || '') + '"></div>' +
    '<div class="form-field full"><label>供需信息来源（可选 · 仅登录用户可见）</label><div class="info-source-search"><input id="f-info_source" maxlength="200" value="' + v(parsed.info_source || '') + '" placeholder="如：厂商渠道 / 内部账号名字 / 微信群" oninput="onInfoSourceInput()"' + (parsed.can_edit_source === false ? ' disabled' : '') + '><input type="hidden" id="f-info_source_user_id" value="' + v(parsed.info_source_user_id == null ? '' : parsed.info_source_user_id) + '"></div><div id="infoSourceHint" class="info-source-hint"></div><div class="help">可直接填写外部渠道；若输入的名字唯一匹配启用内部账号，就会关联账号并获得协同编辑权限。不会显示在分享 H5 或导出的 PDF 中。' + (parsed.can_edit_source === false ? ' 仅建立人或管理员可更改来源账号。' : '') + '</div></div>' +
    '<div class="form-field supply-field" id="supplyFields" style="' + (parsed.direction === 'buy' ? 'display:none' : '') + '"><label>卖家货源类型（供货单）</label>' +
      '<div class="supply-choice" role="radiogroup" aria-label="卖家货源类型">' +
        '<label class="supply-option spot' + (supplyType === 'spot' ? ' selected' : '') + '"><input type="radio" id="f-supply_spot" name="intakeSupplyType" value="spot"' + (supplyType === 'spot' ? ' checked' : '') + ' onchange="syncSupplyType()"><span class="supply-option-body"><span class="supply-option-head"><span class="supply-chip spot"><i class="supply-dot"></i><span class="supply-kind">现货</span></span><span class="supply-option-desc">已有货，可安排交付</span></span></span></label>' +
        '<label class="supply-option futures' + (supplyType === 'futures' ? ' selected' : '') + '"><input type="radio" id="f-supply_futures" name="intakeSupplyType" value="futures"' + (supplyType === 'futures' ? ' checked' : '') + ' onchange="syncSupplyType()"><span class="supply-option-body"><span class="supply-option-head"><span class="supply-chip futures"><i class="supply-dot"></i><span class="supply-kind">期货</span></span><span class="supply-option-desc">需等待排产或到货</span></span></span></label>' +
      '</div>' +
      '<div class="futures-cycle-field" id="futuresCycleField" style="' + (supplyType === 'futures' ? '' : 'display:none') + '"><label for="f-supply_cycle">供货周期 <b class="required-star">*</b></label><input id="f-supply_cycle" maxlength="80" value="' + v(parsed.supply_cycle || '') + '" placeholder="如：45天内 / 2027年3月中旬"><div class="input-tip">仅期货必填：写明从签约到交付的预计周期或日期，最多 80 个字符；卡片会显示「期货 · 你的供货周期」。</div></div>' +
    '</div>' +
    '<div class="form-field full"><label>重点推荐（可选）</label><label class="key-rec-check"><input id="f-featured" type="checkbox"' + (parsed.is_featured ? ' checked' : '') + '><span class="key-rec-sample">★ 重点推荐</span><span class="key-rec-hint">开启后盘面卡片右上显示重点推荐徽章与淡金描边；默认“智能推荐”排序中优先展示。关闭即普通卡片。</span></label></div>' +
    '</div><div class="form-grid three" style="margin-top:6px">' +
    '<div class="form-field"><label>品牌</label><input id="f-brand" value="' + v(parsed.brand || '') + '" placeholder="超微 / 戴尔…"></div>' +
    '<div class="form-field"><label>GPU 型号（可搜索 / 可新增）</label><select id="f-gpu_model" onchange="syncModelCategory()"><option value="">待确认</option>' + modelOpts + missingModelOpt + '</select></div>' +
    '<div class="form-field"><label>商品形态</label><select id="f-product_form" onchange="syncProductFormFields()"><option value=""' + sel(productForm, '') + '>未指定</option><option value="整机"' + sel(productForm, '整机') + '>整机（服务器）</option><option value="模组"' + sel(productForm, '模组') + '>模组（GPU 模组）</option><option value="显卡"' + sel(productForm, '显卡') + '>显卡</option><option value="其他"' + sel(productForm, '其他') + '>其他</option></select></div>' +
    '<div class="form-field"><label>品类</label><input id="f-gpu_category" value="' + v(cat) + '" placeholder="GPU 服务器 / GPU 显卡"></div>' +
    '<div class="form-field"><label>规格</label><input id="f-spec" value="' + v(parsed.spec || '') + '" placeholder="4T / 141G…"></div>' +
    '<div class="form-field" id="f-cx-wrap"' + (isModule ? ' style="display:none"' : '') + '><label>CX 硬件（人工确认）</label><select id="f-cx_version"><option value=""' + sel(parsed.cx_version || '', '') + '>待确认</option><option value="CX7"' + sel(parsed.cx_version, 'CX7') + '>CX7</option><option value="CX8"' + sel(parsed.cx_version, 'CX8') + '>CX8</option><option value="N/A"' + sel(parsed.cx_version, 'N/A') + '>不适用</option></select></div>' +
    '<div class="form-field" id="f-quantity-wrap"' + (isModule ? ' style="display:none"' : '') + '><label>数量</label><input id="f-quantity" type="number" step="any" value="' + num(parsed.quantity) + '"></div>' +
    '<div class="form-field"><label>数量单位</label><input id="f-quantity_unit" value="' + v(parsed.quantity_unit || '台') + '" placeholder="台 / 套 / 张" oninput="syncProductFormFields()"></div>' +
    '<div class="form-field"><label id="f-quantity_min_label">' + (isModule ? '起订量' : '最小数量') + '</label><input id="f-quantity_min" type="number" step="any" value="' + num(parsed.quantity_min) + '"><div class="help" id="f-quantity_min_help"' + (isModule ? '' : ' style="display:none"') + '>只记录起订数量，不记录总数量</div></div>' +
    '<div class="form-field" id="f-quantity_max-wrap"' + (isModule ? ' style="display:none"' : '') + '><label>最大数量</label><input id="f-quantity_max" type="number" step="any" value="' + num(parsed.quantity_max) + '"></div>' +
    '<div class="form-field" id="f-split-wrap"><label>可拆 / 起拆</label><div style="display:flex;gap:6px;align-items:center"><label style="display:flex;align-items:center;gap:4px;font-size:10px;margin:0;white-space:nowrap;flex:none"><input id="f-can_split" type="checkbox" style="width:auto"' + (parsed.can_split ? ' checked' : '') + '>可拆</label><input id="f-split_min" type="number" step="any" value="' + num(parsed.split_min) + '" placeholder="最低数量" style="min-width:0"></div></div>' +
    '<div class="form-field full"><label>货物属性 / 通道标签 <span style="font-size:10px;color:var(--muted)">逗号分隔，如：带绿通</span></label><input id="f-goods_tags" value="' + v(goodsTagsText) + '" placeholder="带绿通"></div>' +
    '</div></div>' +
    '<div class="form-section"><div class="form-section-title">② 金额与居间费</div><div class="form-grid">' +
    '<div class="input-tip" style="grid-column:1/-1;margin:0 0 2px">分签：<b>200+5</b> = 主合同200 + 原单居间合同5（中间方另签居间合同）。买返=买方承担，卖返=卖方承担。</div>' +
    '<div class="form-field"><label id="f-main_money_label">' + (isModule ? '报价单价（每' + v(parsed.quantity_unit || '套') + '）' : '主合同金额') + '</label><input id="f-main_money" value="' + v(moneyInputText(parsed.main_money)) + '" placeholder="如 CNY 2800万"></div>' +
    '<div class="form-field"><label>原单居间合同金额</label><input id="f-commission_money" value="' + v(moneyInputText(parsed.commission_money)) + '" placeholder="原单中间方另签的居间合同金额；无则留空"></div>' +
    '<div class="form-field"><label>上限价（价格上限）</label><input id="f-cap_money" value="' + v(moneyInputText(parsed.cap_money)) + '" placeholder="CNY 2380万"></div>' +
    '<div class="form-field"><label>居间费承担方</label><select id="f-rebate_side"><option value="pending"' + sel(parsed.rebate_side, 'pending') + '>待确认</option><option value="buy"' + sel(parsed.rebate_side, 'buy') + '>买方承担（买返）</option><option value="sell"' + sel(parsed.rebate_side, 'sell') + '>卖方承担（卖返 / 卖价可返）</option><option value="none"' + sel(parsed.rebate_side, 'none') + '>无居间费</option></select></div>' +
    '<div class="form-field"><label>报价口径</label><select id="f-price_basis"><option id="f-price_basis_pending" value="pending"' + sel(parsed.price_basis, 'pending') + '>' + (isModule ? '待确认（总价 / 单套价）' : '待确认（总价 / 单台价）') + '</option><option value="total"' + sel(parsed.price_basis, 'total') + '>总价</option><option id="f-price_basis_unit" value="unit"' + sel(parsed.price_basis, 'unit') + '>' + (isModule ? '单套价' : '单台价') + '</option></select></div>' +
    '<div class="form-field" id="f-rebate_cap_wrap"><label id="f-rebate_cap_label">卖价可返上限（每' + v(parsed.quantity_unit || '套') + '）<span style="font-size:10px;color:var(--muted)">超出转买家返</span></label><div style="display:flex;gap:6px;align-items:center"><select id="f-rebate_cap_currency" style="max-width:92px">' + capCurOpts + '</select><input id="f-rebate_cap_amount" type="number" step="any" value="' + v(capVal) + '" placeholder="如 2" style="min-width:0"><select id="f-rebate_cap_unit" style="max-width:76px"><option value="10000"' + (capUnit === 10000 ? ' selected' : '') + '>万</option><option value="1"' + (capUnit === 1 ? ' selected' : '') + '>元</option></select></div></div>' +
    '<div class="form-field full"><label>发票 / 税务要求</label><input id="f-invoice_mode" maxlength="200" value="' + v(parsed.invoice_mode || '') + '" placeholder="如：专票 13% / 普票 / 含税 / 开票时间"></div>' +
    '</div></div>' +
    '<div class="form-section"><div class="form-section-title">③ 交易地 / 时间 / 流程</div><div class="form-grid three">' +
    '<div class="form-field full"><label>交易地（直接填写）</label><input id="f-trade_location" value="' + v(tradeLoc(parsed) === '交易地待确认' || tradeLoc(parsed) === '待确认' ? '' : tradeLoc(parsed)) + '" placeholder="如：深圳 / 中国香港 / 新加坡 / 香港律师楼"></div>' +
    '<div class="input-tip" style="grid-column:1/-1;margin:0 0 2px">不需要选择“国内 / 海外”分类，直接填写实际交易城市、地点或仓库即可；历史交易地已自动合并到该字段。</div>' +
    '<div class="form-field full"><label>到货 / 可交易日期（可多个，用逗号 / 顿号 / 换行分隔，格式 YYYY-MM-DD）</label><textarea id="f-trade_dates" rows="4" placeholder="2027-01-04&#10;2027-01-05&#10;2027-01-06">' + v((parsed.trade_dates || []).join('\n')) + '</textarea></div>' +
    '<div class="form-field"><label>其他时间说明（可选）</label><input id="f-trade_time" value="' + v(parsed.trade_time || '') + '" placeholder="今天可交易 / 需提前预约"></div>' +
    '<div class="form-field"><label>有效期至</label><input id="f-valid_until" type="date" value="' + v(parsed.valid_until || '') + '"></div>' +
    '<div class="form-field full"><label>交易强制条件（可用顿号、逗号、分号或换行分隔）</label><textarea id="f-requirements" class="auto-grow" rows="2" placeholder="主体审核、仓前验、不动账、验货提货">' + v((parsed.requirements || []).join('\n')) + '</textarea></div>' +
    '<div class="form-field full"><label>交易流程（每行一步，或用 → 分隔）</label><textarea id="f-flow_steps" class="auto-grow" rows="3">' + v(flowInputText(parsed.flow_steps)) + '</textarea></div>' +
    '</div></div>' +
    '<div class="form-section config-intake-section" id="configIntakeSection"' + (isModule ? ' style="display:none"' : '') + '><div class="form-section-title">④ 服务器配置单（可选 · 图片自动识别后可手改）</div>' +
      '<div class="config-ocr-tools"><label class="btn btn-sm config-upload-btn">' + icon('image', 14) + ' 选择配置单图片并自动识别<input id="f-config_image" type="file" accept="image/jpeg,image/png,image/webp,image/bmp" hidden onchange="recognizeConfigImage(this.files && this.files[0])"></label><span id="configOcrStatus">上传供应商配置截图，系统自动识别 SMC 料号、描述和数量；也可以在下方手动填写。</span></div>' +
      '<div class="input-tip">识别结果是可修改初稿：发布前请逐项核对料号、描述、数量，可增删行；原始配置图片会作为附件随单保存，识别不调用外部服务。</div>' +
      '<div id="configEditor" class="config-editor">' + configSheetEditHTML(parsed.config_sheet || {}) + '</div>' +
    '</div>' +
    '<div class="form-section sale-notes-form" id="saleNotesSection" style="' + (parsed.direction === 'buy' ? 'display:none' : '') + '"><div class="form-section-title">⑤ 卖方特别备注（仅出售单）</div><div class="form-field"><label>特别备注（每行一条，每条独立展示）</label><textarea id="f-sale_notes" rows="3" placeholder="例如：支持现场飘 U 验 U&#10;支持提前飘 U 锁货">' + v(saleNotes.join('\n')) + '</textarea></div><div class="input-tip">只在出售方向显示，用于补充卖方的特殊交易安排；保存后进入详情「卖方特别备注」、列表提示、分享 H5 与 PDF。</div></div>' +
    '<div class="form-section"><div class="form-field"><label>⑥ 原始消息（完整保留）</label><textarea id="f-raw_text" rows="2">' + v(parsed.raw_text || '') + '</textarea></div></div>' +
    '<div class="form-actions"><span class="quick-price">' + (editId ? '修改后将保留原编号 ' + esc(parsed.code || '') : '确认后生成 <b>BM-S / BM-D-YYMMDD-NNN</b> 独立编号') + '</span><div class="right"><a class="btn" href="#/listings">取消</a><button class="btn btn-dark" id="intakeSaveBtn" onclick="saveIntakeForm(' + (editId || 'null') + ')">' + (editId ? '保存修改' : '确认并生成供需单 →') + '</button></div></div></form>';
}

function normalizeAccountName(value) { return String(value || '').trim().replace(/\s+/g, ' '); }
function infoSourceExactMatches(value) {
  const key = normalizeAccountName(value);
  if (!key) return [];
  return (state.directory || []).filter(u => normalizeAccountName(u.display_name) === key);
}
function selectInfoSourceAccount(id, name) {
  const input = document.getElementById('f-info_source'); const hidden = document.getElementById('f-info_source_user_id');
  if (input) input.value = name;
  if (hidden) hidden.value = String(id);
  renderInfoSourceHint();
}
function onInfoSourceInput() {
  const input = document.getElementById('f-info_source'); const hidden = document.getElementById('f-info_source_user_id');
  if (!input || !hidden) return;
  const matches = infoSourceExactMatches(input.value);
  const oldId = hidden.value;
  if (matches.length === 1) hidden.value = String(matches[0].id);
  else if (matches.length > 1 && matches.some(u => String(u.id) === oldId)) hidden.value = oldId;
  else hidden.value = '';
  renderInfoSourceHint();
}
function renderInfoSourceHint() {
  const input = document.getElementById('f-info_source'); const hidden = document.getElementById('f-info_source_user_id'); const box = document.getElementById('infoSourceHint');
  if (!input || !hidden || !box) return;
  if (input.disabled) {
    box.innerHTML = hidden.value ? '<span class="is-linked">已关联内部账号 · 可协同编辑</span>' : '<span class="is-text">当前为文字来源或未关联内部账号</span>';
    return;
  }
  const value = input.value.trim();
  const matches = infoSourceExactMatches(value);
  if (!value) { hidden.value = ''; box.innerHTML = '<span class="is-hint">未填写来源；也可以输入“厂商渠道 / 同行推荐”等外部文字。</span>'; return; }
  if (matches.length === 1) {
    hidden.value = String(matches[0].id);
    box.innerHTML = '<span class="is-linked">✓ 匹配到内部账号「' + esc(matches[0].display_name) + '」：保存后该账号可协同编辑这张供需单。</span>';
    return;
  }
  if (matches.length > 1) {
    const oldId = hidden.value;
    if (!matches.some(u => String(u.id) === oldId)) hidden.value = '';
    box.innerHTML = '<span class="is-duplicate">找到 ' + matches.length + ' 个同名内部账号，不会自动授权。请选择具体账号，或改为外部渠道文字：</span><div class="info-source-candidates">' + matches.map(u => '<button type="button" class="candidate' + (String(u.id) === hidden.value ? ' on' : '') + '" onclick="selectInfoSourceAccount(' + Number(u.id) + ',\'' + jsq(u.display_name) + '\')">' + esc(u.display_name) + ' · 内部账号' + (String(u.id) === hidden.value ? ' ✓ 已选' : '') + '</button>').join('') + '</div>';
    return;
  }
  hidden.value = '';
  box.innerHTML = '<span class="is-text">未匹配启用内部账号：只保存为文字来源，不授予任何编辑权限。</span>';
}

function syncModelCategory() {
  const name = document.getElementById('f-gpu_model').value;
  const m = state.models.find(x => x.name === name);
  if (m) {
    const c = document.getElementById('f-gpu_category'); if (c && !c.value) c.value = m.category;
    const u = document.getElementById('f-quantity_unit'); if (u && (!u.value || u.value === '台' || u.value === '张')) u.value = m.unit;
  }
}
function toggleSaleNotesSection(direction) {
  const el = document.getElementById('saleNotesSection');
  if (el) el.style.display = direction === 'sell' ? '' : 'none';
  const sf = document.getElementById('supplyFields');
  if (sf) sf.style.display = direction === 'sell' ? '' : 'none';
  syncSupplyType();
  syncProductFormFields();
}
function syncSupplyType() {
  const chosen = document.querySelector('input[name="intakeSupplyType"]:checked');
  const type = chosen ? chosen.value : 'spot';
  const wrap = document.getElementById('futuresCycleField');
  if (wrap) wrap.style.display = type === 'futures' ? '' : 'none';
  document.querySelectorAll('.supply-option').forEach(el => {
    const input = el.querySelector('input[type="radio"]');
    el.classList.toggle('selected', !!(input && input.checked));
  });
}
function syncProductFormFields() {
  const pfEl = document.getElementById('f-product_form');
  if (!pfEl) return;
  const dirEl = document.getElementById('f-direction');
  const dir = dirEl ? dirEl.value : 'sell';
  const pf = pfEl.value || '';
  const isModule = pf === '模组';
  const show = (id, visible) => { const e = document.getElementById(id); if (e) e.style.display = visible ? '' : 'none'; };
  show('f-quantity-wrap', !isModule);
  show('f-quantity_max-wrap', !isModule);
  show('f-split-wrap', true);
  show('f-cx-wrap', !isModule);
  show('configIntakeSection', !isModule);
  const unitEl = document.getElementById('f-quantity_unit');
  const catEl = document.getElementById('f-gpu_category');
  if (isModule) {
    if (unitEl && ['', '台', '张', '片', '套'].includes(unitEl.value.trim())) unitEl.value = '套';
    if (catEl && ['', 'GPU 服务器', 'GPU 整柜 / 服务器', 'GPU 显卡'].includes(catEl.value.trim())) catEl.value = 'GPU 模组';
  } else if (pf) {
    if (catEl && catEl.value.trim() === 'GPU 模组') catEl.value = pf === '显卡' ? 'GPU 显卡' : 'GPU 服务器';
    if (unitEl && unitEl.value.trim() === '套') unitEl.value = pf === '显卡' ? '张' : '台';
  }
  const unit = (unitEl && unitEl.value.trim()) || (isModule ? '套' : '台');
  const minLabel = document.getElementById('f-quantity_min_label'); if (minLabel) minLabel.textContent = isModule ? '起订量' : '最小数量';
  const minHelp = document.getElementById('f-quantity_min_help'); if (minHelp) minHelp.style.display = isModule ? '' : 'none';
  const mainLabel = document.getElementById('f-main_money_label'); if (mainLabel) mainLabel.textContent = (isModule && dir === 'sell') ? ('报价单价（每' + unit + '）') : '主合同金额';
  const capWrap = document.getElementById('f-rebate_cap_wrap'); if (capWrap) capWrap.style.display = dir === 'sell' ? '' : 'none';
  const capLabel = document.getElementById('f-rebate_cap_label'); if (capLabel) capLabel.innerHTML = '卖价可返上限（每' + esc(unit) + '）<span style="font-size:10px;color:var(--muted)">超出转买家返</span>';
  const basisPending = document.getElementById('f-price_basis_pending'); if (basisPending) basisPending.textContent = isModule ? '待确认（总价 / 单套价）' : '待确认（总价 / 单台价）';
  const basisUnit = document.getElementById('f-price_basis_unit'); if (basisUnit) basisUnit.textContent = (isModule || unit === '套') ? '单套价' : '单台价';
}

/* v1.8: buyer procurement form — fixed skeleton + dynamic requirement items. */
function buyerReqRowHTML(item) {
  const it = (item && typeof item === 'object') ? item : { text: String(item || '') };
  const levels = [['hard', '硬性'], ['priority', '优先'], ['negotiable', '可谈']];
  const categories = ['交易结构', '付款', '证照', '代采协议', '验资', '合同', '交付', '验收', '税务', '保密', '主体审核', '其他'];
  const visibilities = [['public', '对外可见'], ['internal', '仅内部']];
  const opt = (list, cur) => list.map(x => '<option value="' + esc(x[0]) + '"' + (cur === x[0] ? ' selected' : '') + '>' + esc(x[1]) + '</option>').join('');
  const catCur = categories.includes(it.category) ? it.category : '其他';
  const catOpts = categories.map(c => '<option value="' + esc(c) + '"' + (catCur === c ? ' selected' : '') + '>' + esc(c) + '</option>').join('') + (it.category && !categories.includes(it.category) ? '<option value="' + esc(it.category) + '" selected>' + esc(it.category) + '</option>' : '');
  return '<div class="buyer-req-row" data-buyer-req><div class="buyer-req-main">' +
    '<input class="buyer-req-text" maxlength="500" value="' + esc(it.text || '') + '" placeholder="描述买方的特殊或强制要求">' +
    '<div class="buyer-req-meta">' +
      '<label>级别 <select class="buyer-req-level">' + opt(levels, it.level || 'hard') + '</select></label>' +
      '<label>分类 <select class="buyer-req-category">' + catOpts + '</select></label>' +
      '<label>可见 <select class="buyer-req-visibility">' + opt(visibilities, it.visibility || 'internal') + '</select></label>' +
      '<button type="button" class="btn btn-sm buyer-req-del" onclick="removeBuyerReqRow(this)">删除</button>' +
    '</div></div></div>';
}
function addBuyerReqRow(item) {
  const box = document.getElementById('buyerReqList'); if (!box) return;
  const empty = box.querySelector('.buyer-req-empty'); if (empty) empty.remove();
  box.insertAdjacentHTML('beforeend', buyerReqRowHTML(item || { text: '', level: 'hard', category: '其他', visibility: 'internal' }));
  const rows = box.querySelectorAll('[data-buyer-req]'); const last = rows[rows.length - 1];
  const input = last && last.querySelector('.buyer-req-text'); if (input) input.focus();
}
function removeBuyerReqRow(btn) {
  const row = btn && btn.closest('[data-buyer-req]'); if (row) row.remove();
  const box = document.getElementById('buyerReqList');
  if (box && !box.querySelector('[data-buyer-req]')) box.innerHTML = '<div class="buyer-req-empty">暂无特殊要求，可点击下方“添加一条要求”。</div>';
}
function toggleBuyerStructure() {
  const sel = document.getElementById('b-trade_structure');
  const wrap = document.getElementById('buyerASignFields');
  if (wrap) wrap.style.display = sel && sel.value === 'a_sign_b_pay' ? '' : 'none';
  syncBuyerHandshake();
}
function syncBuyerHandshake() {
  const sel = document.getElementById('f-can_split');
  const wrap = document.getElementById('buyerHandshakeQtyField');
  const inp = document.getElementById('f-split_min');
  if (!sel || !wrap || !inp) return;
  const agreed = sel.value === 'yes';
  wrap.style.display = agreed ? '' : 'none';
  inp.disabled = !agreed;
  if (!agreed) inp.value = '';
}
function renderIntakeResult(parsed, editId) {
  return parsed && parsed.direction === 'buy' ? buyerResultHTML(parsed, editId) : intakeResultHTML(parsed, editId);
}
function buyerResultHTML(parsed, editId) {
  const v = x => esc(x == null ? '' : x);
  const num = x => x == null ? '' : esc(String(x));
  const sel = (cur, val) => cur === val ? ' selected' : '';
  const profile = (parsed.buyer_profile && typeof parsed.buyer_profile === 'object') ? parsed.buyer_profile : {};
  const own = (k) => Object.prototype.hasOwnProperty.call(profile, k);
  const preferSell = own('rebate_prefer_sell') ? !!profile.rebate_prefer_sell : parsed.rebate_side === 'sell';
  const acceptBuy = own('rebate_accept_buy') ? !!profile.rebate_accept_buy : parsed.rebate_side === 'buy';
  const structure = profile.trade_structure === 'a_sign_b_pay' ? 'a_sign_b_pay' : 'direct';
  const warnings = parsed.warnings || [];
  const warnHtml = warnings.length ? '<div class="parse-warn"><b>请确认以下 ' + warnings.length + ' 项</b><ul>' + warnings.map(w => '<li>' + esc(w) + '</li>').join('') + '</ul></div>' : '<div class="parse-warn" style="background:#f7fbe9;border-color:#dce8bc;color:#4c651b"><b>识别完成</b>请确认字段与特殊要求后生成采购需求单；原文始终保留，系统只提供识别建议。</div>';
  const modelOpts = state.models.map(m => '<option value="' + v(m.name) + '"' + sel(parsed.gpu_model, m.name) + '>' + v(m.name) + '</option>').join('');
  const missingModelOpt = parsed.gpu_model && !state.models.some(m => m.name === parsed.gpu_model) ? '<option selected>' + v(parsed.gpu_model) + '</option>' : '';
  const statusDefault = editId ? (parsed.status || 'active') : 'pending';
  const reqs = Array.isArray(profile.requirements) ? profile.requirements : [];
  const reqRows = reqs.length ? reqs.map(buyerReqRowHTML).join('') : '<div class="buyer-req-empty">暂无特殊要求，可点击下方“添加一条要求”。</div>';
  const invoiceMode = parsed.invoice_mode || profile.invoice_requirement || '';
  const tradeDatesText = (parsed.trade_dates || []).join('\n');
  const buyerHandshakeYes = !!parsed.can_split;
  return '<form id="intakeForm" class="buyer-intake-form" onsubmit="return false"><div class="panel-title" style="margin-bottom:2px">采购需求草稿 <span class="meta">' + (editId ? '正在编辑 ' + esc(parsed.code || '') : '确认后生成 BM-D 独立编号') + '</span></div>' +
    '<div class="buyer-lead">系统已从原话识别出采购标的、价格与交易条件；固定字段保持统一，每次不同的特殊要求拆成可增删的独立条目，确认后才入库。</div>' + warnHtml +
    '<div class="form-section"><div class="form-section-title">① 核心采购需求</div><div class="form-grid three">' +
      '<div class="form-field full"><label>采购标题</label><input id="f-title" value="' + v(parsed.title || '') + '" placeholder="如 采购超微 / Dell B300 4T CX8"></div>' +
      '<div class="form-field"><label>品牌（可多填）</label><input id="f-brand" value="' + v(parsed.brand || '') + '" placeholder="超微 / Dell"></div>' +
      '<div class="form-field"><label>GPU 型号（可搜索 / 可选推荐）</label><select id="f-gpu_model" onchange="syncModelCategory()"><option value="">待确认</option>' + modelOpts + missingModelOpt + '</select></div>' +
      '<div class="form-field"><label>规格</label><input id="f-spec" value="' + v(parsed.spec || '') + '" placeholder="4T / 141G…"></div>' +
      '<div class="form-field"><label>CX 硬件</label><select id="f-cx_version"><option value=""' + sel(parsed.cx_version || '', '') + '>待确认</option><option value="CX7"' + sel(parsed.cx_version, 'CX7') + '>CX7</option><option value="CX8"' + sel(parsed.cx_version, 'CX8') + '>CX8</option><option value="N/A"' + sel(parsed.cx_version, 'N/A') + '>不适用</option></select></div>' +
      '<div class="form-field"><label>采购数量 <span class="buyer-soft">可不填，后补</span></label><input id="f-quantity" type="number" step="any" value="' + num(parsed.quantity) + '" placeholder="待填写"></div>' +
      '<div class="form-field"><label>单位</label><input id="f-quantity_unit" value="' + v(parsed.quantity_unit || '台') + '" placeholder="台 / 张"></div>' +
      '<div class="form-field"><label>目标采购价</label><input id="f-main_money" value="' + v(moneyInputText(parsed.main_money)) + '" placeholder="如 CNY 2350万"></div>' +
      '<div class="form-field"><label>价格口径</label><select id="f-price_basis"><option value="pending"' + sel(parsed.price_basis || 'pending', 'pending') + '>待确认（总价 / 单台价）</option><option value="total"' + sel(parsed.price_basis, 'total') + '>总价</option><option value="unit"' + sel(parsed.price_basis, 'unit') + '>单台价</option></select></div>' +
      '<div class="form-field"><label>GPU 品类</label><input id="f-gpu_category" value="' + v(parsed.gpu_category || '') + '" placeholder="GPU 服务器 / GPU 显卡"></div>' +
      '<div class="form-field"><label>最小可接受数量 <span class="buyer-soft">数量区间</span></label><input id="f-quantity_min" type="number" step="any" value="' + num(parsed.quantity_min) + '" placeholder="选填，如 4"></div>' +
      '<div class="form-field"><label>最大可接受数量</label><input id="f-quantity_max" type="number" step="any" value="' + num(parsed.quantity_max) + '" placeholder="选填，如 8"></div>' +
    '</div></div>' +
    '<div class="form-section"><div class="form-section-title">② 返点偏好与交易结构</div><div class="buyer-pref-grid">' +
      '<label class="buyer-check' + (preferSell ? ' on' : '') + '" onclick="setTimeout(()=>this.classList.toggle(\'on\',this.querySelector(\'input\').checked),0)"><input type="checkbox" id="b-prefer-sell"' + (preferSell ? ' checked' : '') + '><span><b>卖方返 <i class="buyer-badge prefer">优先</i></b><small>优先由卖方承担返点 / 让利</small></span></label>' +
      '<label class="buyer-check' + (acceptBuy ? ' on' : '') + '" onclick="setTimeout(()=>this.classList.toggle(\'on\',this.querySelector(\'input\').checked),0)"><input type="checkbox" id="b-accept-buy"' + (acceptBuy ? ' checked' : '') + '><span><b>买方返 <i class="buyer-badge fallback">可接受 / 兜底</i></b><small>卖家不能返时，采购方也可以承担</small></span></label>' +
    '</div><div class="form-grid" style="margin-top:10px">' +
      '<div class="form-field"><label>交易结构</label><select id="b-trade_structure" onchange="toggleBuyerStructure()"><option value="direct"' + sel(structure, 'direct') + '>直接采购（采购方自己签约、自己付款）</option><option value="a_sign_b_pay"' + sel(structure, 'a_sign_b_pay') + '>A签B付（由最终买家安排的签约公司签合同，最终买家付款）</option></select></div>' +
    '</div>' +
    '<div class="buyer-asign" id="buyerASignFields" style="' + (structure === 'a_sign_b_pay' ? '' : 'display:none') + '">' +
      '<div class="buyer-asign-title">A签B付 · 签约与付款安排 <span class="buyer-soft">最终买家 B → 出具代采协议 → 签约公司 A → 卖方</span></div>' +
      '<div class="form-grid three">' +
        '<div class="form-field"><label>最终买家 / 实际付款方 <span class="buyer-flag private">仅内部</span></label><input id="b-final_buyer_internal" maxlength="80" value="' + v(profile.final_buyer_internal || '') + '" placeholder="如：兵团（仅内部可见）"></div>' +
        '<div class="form-field"><label>签约公司（A方）</label><input id="b-signing_company" maxlength="120" value="' + v(profile.signing_company || '') + '" placeholder="由最终买家安排，名称待补充"></div>' +
        '<div class="form-field"><label>付款主体（B方）</label><input id="b-payment_party_display" value="最终买家 · 固定" disabled></div>' +
      '</div>' +
      '<div class="buyer-check-grid">' +
        '<label class="buyer-check"><input type="checkbox" id="b-agent_agreement_confirm"' + (profile.agent_agreement_confirm ? ' checked' : '') + '><span><b>接受《代采协议》安排</b><small>最终买家向签约公司出具；线上仅确认状态，不强制上传</small></span></label>' +
        '<label class="buyer-check"><input type="checkbox" id="b-final_buyer_not_sign"' + (profile.final_buyer_not_sign ? ' checked' : '') + '><span><b>最终买家不直接签合同</b><small>合同由最终买家安排的签约公司签署</small></span></label>' +
        '<label class="buyer-check"><input type="checkbox" id="b-license_not_online"' + (profile.license_not_online ? ' checked' : '') + '><span><b>不线上提供营业执照</b><small>不要求最终买家上传或在线发送证照</small></span></label>' +
        '<label class="buyer-check"><input type="checkbox" id="b-onsite_verification"' + (profile.onsite_verification ? ' checked' : '') + '><span><b>可现场配合验资</b><small>时间、地点及方式另行确认</small></span></label>' +
      '</div>' +
      '<div class="buyer-privacy-note">最终买家名称、签约公司、证照与内部备注默认仅内部留存；对外只展示交易结构与公开要求说明。</div>' +
    '</div></div>' +
    '<div class="form-section buyer-req-section"><div class="form-section-title">③ 买方特殊 / 强制要求</div>' +
      '<div class="buyer-req-hint">每次采购都可能变化：可勾选/新增/删除独立条目，标注“硬性 / 优先 / 可谈”与“对外 / 仅内部”。系统只生成草稿，不满足的硬性条件建议不推进。</div>' +
      '<div id="buyerReqList" class="buyer-req-list">' + reqRows + '</div>' +
      '<button type="button" class="btn btn-sm buyer-req-add" onclick="addBuyerReqRow()">＋ 添加一条要求</button>' +
      '<div class="buyer-note-grid">' +
        '<div class="form-field"><label>对外要求说明 <span class="buyer-flag public">对外可见</span><span class="buyer-soft">卖方 / 签约方可见，可继续补充</span></label><textarea id="b-external_requirements" class="auto-grow" rows="3" maxlength="2000">' + v(profile.external_requirements || '') + '</textarea></div>' +
        '<div class="form-field"><label>内部备注 <span class="buyer-flag private">仅内部可见</span><span class="buyer-soft">不对外展示</span></label><textarea id="b-internal_note" class="auto-grow" rows="3" maxlength="2000">' + v(profile.internal_note || '') + '</textarea></div>' +
      '</div>' +
    '</div>' +
    '<div class="form-section"><div class="form-section-title">④ 交付、验收与交易流程</div><div class="form-grid three">' +
      '<div class="form-field"><label>交易 / 交货地点</label><input id="f-trade_location" value="' + v(tradeLoc(parsed) === '交易地待确认' || tradeLoc(parsed) === '待确认' ? '' : tradeLoc(parsed)) + '" placeholder="如：中国香港 / 深圳"></div>' +
      '<div class="form-field"><label>期望交付</label><input id="b-expected_delivery" maxlength="80" value="' + v(profile.expected_delivery || '') + '" placeholder="如：45天内 / 待确认"></div>' +
      '<div class="form-field"><label>有效期至</label><input id="f-valid_until" type="date" value="' + v(parsed.valid_until || '') + '"></div>' +
      '<div class="form-field"><label>付款方式</label><input id="b-payment_terms" maxlength="200" value="' + v(profile.payment_terms || '') + '" placeholder="如：验资后付款 / 待确认"></div>' +
      '<div class="form-field"><label>是否同意握手单</label><select id="f-can_split" onchange="syncBuyerHandshake()"><option value="no"' + (buyerHandshakeYes ? '' : ' selected') + '>不同意</option><option value="yes"' + (buyerHandshakeYes ? ' selected' : '') + '>同意</option></select></div>' +
      '<div class="form-field" id="buyerHandshakeQtyField"' + (buyerHandshakeYes ? '' : ' style="display:none"') + '><label>握手单数量 <span class="buyer-soft">同意后必填</span></label><input id="f-split_min" type="number" min="1" step="1" value="' + (buyerHandshakeYes ? num(parsed.split_min) : '') + '" placeholder="如 2"' + (buyerHandshakeYes ? '' : ' disabled') + '></div>' +
      '<div class="form-field full"><label>可交易 / 到货日期 <span class="buyer-soft">可多个，用逗号或换行分隔，格式 YYYY-MM-DD</span></label><textarea id="f-trade_dates" rows="2" placeholder="示例：2027-01-04，2027-01-05">' + v(tradeDatesText) + '</textarea></div>' +
      '<div class="form-field"><label>其他时间说明</label><input id="f-trade_time" maxlength="80" value="' + v(parsed.trade_time || '') + '" placeholder="如：今天可交易 / 需提前预约"></div>' +
      '<div class="form-field full"><label>交易流程 <span class="buyer-soft">每行一步，或用 → 分隔</span></label><textarea id="f-flow_steps" class="auto-grow" rows="3" placeholder="示例：确认签约公司主体 → 出具代采协议 → 现场核验 → 签约付款 → 交付验收">' + v(flowInputText(parsed.flow_steps)) + '</textarea><div class="help">对应后台 flow_steps；保存后在详情「交易流程」按步骤展示，并进入客户 H5 / PDF 与 Android 详情。</div></div>' +
    '</div></div>' +
    '<div class="form-section"><div class="form-section-title">⑤ 开票、配置与更多交易字段</div><div class="form-grid three">' +
      '<div class="form-field"><label>发票 / 税务要求 <span class="buyer-soft">写入后台 invoice_mode</span></label><input id="f-invoice_mode" maxlength="200" value="' + v(invoiceMode) + '" placeholder="如：专票 13% / 普票 / 含税 / 开票时间"></div>' +
      '<div class="form-field"><label>最高可接受价 <span class="buyer-soft">上限价 cap_money</span></label><input id="f-cap_money" value="' + v(moneyInputText(parsed.cap_money)) + '" placeholder="如 CNY 2400万"></div>' +
      '<div class="form-field full"><label>服务器配置单 <span class="buyer-soft">可选 · 与出售单共用 OCR/编辑组件</span></label><div class="config-ocr-tools"><label class="btn btn-sm config-upload-btn">' + icon('image', 14) + ' 选择配置单图片并自动识别<input id="f-config_image" type="file" accept="image/jpeg,image/png,image/webp,image/bmp" hidden onchange="recognizeConfigImage(this.files && this.files[0])"></label><span id="configOcrStatus">上传配置截图自动识别 SMC 料号、描述和数量；也可手动填写。</span></div><div class="input-tip">识别结果是可修改初稿：发布前请逐项核对料号、描述、数量，可增删行；原图随附件保存。</div><div id="configEditor" class="config-editor">' + configSheetEditHTML(parsed.config_sheet || {}) + '</div></div>' +
    '</div></div>' +
    '<div class="form-section"><div class="form-section-title">⑥ 内部信息与原始消息</div><div class="form-grid three">' +
      '<div class="form-field full"><label>供需信息来源（可选 · 仅登录用户可见）</label><div class="info-source-search"><input id="f-info_source" maxlength="200" value="' + v(parsed.info_source || '') + '" placeholder="如：厂商渠道 / 内部账号名字 / 微信群" oninput="onInfoSourceInput()"' + (parsed.can_edit_source === false ? ' disabled' : '') + '><input type="hidden" id="f-info_source_user_id" value="' + v(parsed.info_source_user_id == null ? '' : parsed.info_source_user_id) + '"></div><div id="infoSourceHint" class="info-source-hint"></div><div class="help">可直接填写外部渠道；若输入的名字唯一匹配启用内部账号，就会关联账号并获得协同编辑权限。</div></div>' +
      '<div class="form-field"><label>状态</label><select id="f-status"><option value="pending"' + sel(statusDefault, 'pending') + '>待确认</option><option value="active"' + sel(statusDefault, 'active') + '>有效</option><option value="matching"' + sel(statusDefault, 'matching') + '>匹配中</option><option value="locked"' + sel(statusDefault, 'locked') + '>已锁定</option></select></div>' +
      '<div class="form-field"><label>重点推荐（可选）</label><label class="key-rec-check"><input id="f-featured" type="checkbox"' + (parsed.is_featured ? ' checked' : '') + '><span class="key-rec-hint">开启后盘面卡片显示重点推荐</span></label></div>' +
      '<div class="form-field full"><label>原始消息（完整保留）</label><textarea id="f-raw_text" rows="2">' + v(parsed.raw_text || '') + '</textarea></div>' +
    '</div></div>' +
    '<div class="form-actions"><span class="quick-price">' + (editId ? '修改后保留原编号 ' + esc(parsed.code || '') : '确认后生成 <b>BM-D-YYMMDD-NNN</b> 采购需求单') + '</span><div class="right"><a class="btn" href="#/listings">取消</a><button class="btn btn-dark" id="intakeSaveBtn" onclick="saveBuyerIntakeForm(' + (editId || 'null') + ')">' + (editId ? '保存修改' : '确认并生成采购需求单 →') + '</button></div></div></form>';
}

async function parseIntake() {
  const text = (document.getElementById('intakeText').value || '').trim();
  if (!text) { toast('请先粘贴原始消息'); return; }
  const btn = document.getElementById('intakeParseBtn'); if (btn) btn.disabled = true;
  try {
    const r = await api('/api/intake/parse', jsonBody('POST', { text }));
    intakeState.parsed = r.parsed; intakeState.editId = null; intakeState.configFile = null;
    const box = document.getElementById('intakeResult');
    box.innerHTML = renderIntakeResult(r.parsed, null);
    if (r.parsed && r.parsed.direction === 'buy') toggleBuyerStructure(); else { syncSupplyType(); syncProductFormFields(); }
    bindAutoGrowTextareas(box);
    renderInfoSourceHint();
    box.scrollIntoView({ behavior: 'smooth', block: 'start' });
    toast(r.parsed && r.parsed.direction === 'buy' ? '识别完成：已生成可编辑采购需求草稿，请确认' : '识别完成，请检查并确认字段');
  } catch (e) { if (e.message !== 'unauth') toast(e.message); }
  if (btn) btn.disabled = false;
}

function readNum(id) { const v = document.getElementById(id).value; return v === '' ? null : Number(v); }
async function saveIntakeForm(editId) {
  const gv = id => { const e = document.getElementById(id); return e ? e.value : ''; };
  const parsedDates = parseTradeDateInput(gv('f-trade_dates'));
  if (parsedDates.error) { toast('日期格式不正确：' + parsedDates.error + '，请使用 YYYY-MM-DD'); return; }
  const direction = gv('f-direction');
  const chosenSupply = document.querySelector('input[name="intakeSupplyType"]:checked');
  const supplyType = direction === 'sell' ? (chosenSupply ? chosenSupply.value : 'spot') : '';
  const supplyCycle = direction === 'sell' && supplyType === 'futures' ? gv('f-supply_cycle').trim() : '';
  if (supplyType === 'futures' && !supplyCycle) {
    toast('期货供货单必须填写供货周期');
    const cycleEl = document.getElementById('f-supply_cycle');
    if (cycleEl) { cycleEl.focus(); cycleEl.scrollIntoView({ block: 'center', behavior: 'smooth' }); }
    return;
  }
  if (supplyCycle.length > 80) { toast('供货周期不能超过 80 个字符'); return; }
  const saleNotes = gv('f-direction') === 'sell'
    ? gv('f-sale_notes').split(/\n+/).map(s => s.trim().replace(/^[\s•·\-–—]+/, '')).filter(Boolean)
    : [];
  const req = gv('f-requirements').split(/[，,、;；\n]+/).map(s => s.trim()).filter(Boolean);
  const flow = gv('f-flow_steps').split(/\n|→|->/).map(s => s.trim()).filter(Boolean).map(x => ({ title: x }));
  const tradeLoc = gv('f-trade_location').trim();
  const productForm = gv('f-product_form');
  const isModule = direction === 'sell' && productForm === '模组';
  const capRaw = gv('f-rebate_cap_amount').trim();
  const capNum = capRaw === '' ? 0 : Number(capRaw);
  let rebateCap = [];
  if (direction === 'sell' && Number.isFinite(capNum) && capNum > 0) {
    const capCurrency = (gv('f-rebate_cap_currency') || '').trim().toUpperCase();
    const capMultiplier = Number(gv('f-rebate_cap_unit') || 10000);
    rebateCap = [{ currency: capCurrency, amount: Math.round(capNum * capMultiplier * 100) / 100 }];
  }
  const goodsTags = gv('f-goods_tags').split(/[，,、;；\n]+/).map(s => s.trim()).filter(Boolean);
  const body = {
    direction: direction, status: gv('f-status'), supply_type: supplyType, supply_cycle: supplyCycle, title: gv('f-title'), info_source: gv('f-info_source').trim(), info_source_user_id: (gv('f-info_source_user_id') ? Number(gv('f-info_source_user_id')) : null), brand: gv('f-brand'), gpu_model: gv('f-gpu_model'),
    gpu_category: gv('f-gpu_category'), spec: gv('f-spec'), cx_version: gv('f-cx_version'), product_form: productForm, quantity: isModule ? null : readNum('f-quantity'),
    quantity_unit: gv('f-quantity_unit') || (isModule ? '套' : '台'), quantity_min: readNum('f-quantity_min'), quantity_max: isModule ? null : readNum('f-quantity_max'),
    can_split: document.getElementById('f-can_split').checked, is_featured: document.getElementById('f-featured').checked, split_min: readNum('f-split_min'), price_basis: gv('f-price_basis'),
    main_money: gv('f-main_money'), commission_money: gv('f-commission_money'),
    rebate_side: gv('f-rebate_side'), cap_money: gv('f-cap_money'), invoice_mode: gv('f-invoice_mode').trim(),
    rebate_cap_money: rebateCap, goods_tags: goodsTags,
    trade_location: tradeLoc, config_sheet: readConfigSheetFromForm(), trade_time: gv('f-trade_time'), trade_dates: parsedDates.dates,
    valid_until: gv('f-valid_until'), requirements: req, sale_notes: saleNotes, flow_steps: flow, raw_text: gv('f-raw_text'),
    trade_tags: (intakeState.parsed && intakeState.parsed.trade_tags) || [],
  };
  if ((body.main_money || '').trim() && body.main_money !== undefined && body.main_money === '') body.main_money = '';
  // trade tags can be stale after edits; recompute the visible ones
  body.trade_tags = [];
  if ((gv('f-main_money').match(/\+/) || '').length) body.trade_tags.push('组合付款');
  if (parsedDates.dates.length > 1) body.trade_tags.push(parsedDates.dates.length + ' 个可交易日');
  else if (parsedDates.dates.length === 1) { const p = tradeDateParts(parsedDates.dates[0]); body.trade_tags.push((p ? p.md : parsedDates.dates[0]) + ' 可交易'); }
  else if (gv('f-trade_time')) body.trade_tags.push(gv('f-trade_time'));
  const btn = document.getElementById('intakeSaveBtn'); if (btn) btn.disabled = true;
  try {
    let r;
    if (editId) r = await api('/api/listings/' + editId, jsonBody('PATCH', body));
    else r = await api('/api/listings', jsonBody('POST', { ...body, _from_parse: true }));
    const id = editId || r.item.id;
    const filesToUpload = [...(intakeState.files || [])];
    if (intakeState.configFile) filesToUpload.push(intakeState.configFile);
    if (filesToUpload.length) {
      const fd = new FormData(); filesToUpload.forEach(f => fd.append('files', f));
      try { await api('/api/listings/' + id + '/attachments', { method: 'POST', body: fd }); } catch (e) { toast('记录已创建，但附件上传失败：' + e.message); }
    }
    toast(editId ? '已保存修改' : '已生成 ' + r.item.code);
    intakeState = { parsed: null, editId: null, files: [], configFile: null };
    location.hash = '#/listing/' + id;
  } catch (e) { if (e.message !== 'unauth') toast(e.message); if (btn) btn.disabled = false; }
}

async function saveBuyerIntakeForm(editId) {
  const gv = id => { const e = document.getElementById(id); return e ? e.value : ''; };
  const ck = id => { const e = document.getElementById(id); return !!(e && e.checked); };
  const tradeStructure = gv('b-trade_structure') === 'a_sign_b_pay' ? 'a_sign_b_pay' : 'direct';
  const preferSell = ck('b-prefer-sell');
  const acceptBuy = ck('b-accept-buy');
  const rebateSide = preferSell ? 'sell' : (acceptBuy ? 'buy' : 'pending');
  const reqs = Array.from(document.querySelectorAll('#buyerReqList [data-buyer-req]')).map(row => ({
    text: ((row.querySelector('.buyer-req-text') || {}).value || '').trim(),
    level: ((row.querySelector('.buyer-req-level') || {}).value || 'hard'),
    category: ((row.querySelector('.buyer-req-category') || {}).value || '其他'),
    visibility: ((row.querySelector('.buyer-req-visibility') || {}).value || 'internal'),
  })).filter(x => x.text);
  const parsedDates = parseTradeDateInput(gv('f-trade_dates'));
  if (parsedDates.error) { toast('日期格式不正确：' + parsedDates.error + '，请使用 YYYY-MM-DD'); return; }
  const flow = gv('f-flow_steps').split(/\n|→|->/).map(s => s.trim()).filter(Boolean).map(x => ({ title: x }));
  const handshakeYes = gv('f-can_split') === 'yes';
  const handshakeQty = readNum('f-split_min');
  if (handshakeYes && !(Number(handshakeQty) > 0)) { toast('同意握手单时必须填写大于 0 的握手单数量'); return; }
  const aSign = tradeStructure === 'a_sign_b_pay';
  const profile = {
    trade_structure: tradeStructure,
    rebate_prefer_sell: preferSell,
    rebate_accept_buy: acceptBuy,
    final_buyer_internal: gv('b-final_buyer_internal').trim(),
    signing_company: gv('b-signing_company').trim(),
    payment_party: aSign ? 'final_buyer' : '',
    agent_agreement_confirm: aSign && ck('b-agent_agreement_confirm'),
    final_buyer_not_sign: aSign && ck('b-final_buyer_not_sign'),
    license_not_online: aSign && ck('b-license_not_online'),
    onsite_verification: aSign && ck('b-onsite_verification'),
    expected_delivery: gv('b-expected_delivery').trim(),
    payment_terms: gv('b-payment_terms').trim(),
    external_requirements: gv('b-external_requirements').trim(),
    internal_note: gv('b-internal_note').trim(),
    requirements: reqs,
  };
  const body = {
    direction: 'buy', status: gv('f-status') || 'pending', title: gv('f-title').trim(),
    info_source: gv('f-info_source').trim(),
    info_source_user_id: (gv('f-info_source_user_id') ? Number(gv('f-info_source_user_id')) : null),
    brand: gv('f-brand').trim(), gpu_model: gv('f-gpu_model'), gpu_category: gv('f-gpu_category').trim(),
    spec: gv('f-spec').trim(), cx_version: gv('f-cx_version'), quantity: readNum('f-quantity'),
    quantity_unit: gv('f-quantity_unit').trim() || '台', quantity_min: readNum('f-quantity_min'), quantity_max: readNum('f-quantity_max'),
    can_split: handshakeYes, split_min: handshakeYes ? handshakeQty : null,
    is_featured: ck('f-featured'), price_basis: gv('f-price_basis'), main_money: gv('f-main_money').trim(),
    rebate_side: rebateSide, trade_location: gv('f-trade_location').trim(), valid_until: gv('f-valid_until'),
    trade_dates: parsedDates.dates, trade_time: gv('f-trade_time').trim(), flow_steps: flow,
    invoice_mode: gv('f-invoice_mode').trim(), cap_money: gv('f-cap_money').trim(),
    config_sheet: readConfigSheetFromForm(), raw_text: gv('f-raw_text'), buyer_profile: profile,
  };
  const btn = document.getElementById('intakeSaveBtn'); if (btn) btn.disabled = true;
  try {
    let r;
    if (editId) r = await api('/api/listings/' + editId, jsonBody('PATCH', body));
    else r = await api('/api/listings', jsonBody('POST', { ...body, _from_parse: true }));
    const id = editId || r.item.id;
    const filesToUpload = [...(intakeState.files || [])];
    if (intakeState.configFile) filesToUpload.push(intakeState.configFile);
    if (filesToUpload.length) {
      const fd = new FormData(); filesToUpload.forEach(f => fd.append('files', f));
      try { await api('/api/listings/' + id + '/attachments', { method: 'POST', body: fd }); } catch (e) { toast('记录已创建，但附件上传失败：' + e.message); }
    }
    toast(editId ? '采购需求已保存' : '已生成采购需求单 ' + r.item.code);
    intakeState = { parsed: null, editId: null, files: [], configFile: null };
    location.hash = '#/listing/' + id;
  } catch (e) { if (e.message !== 'unauth') toast(e.message); if (btn) btn.disabled = false; }
}

async function showIntake(params) {
  const seq = ++routeSeq;
  const editId = params.get('edit') ? Number(params.get('edit')) : null;
  const pageTitle = editId ? '编辑供需单' : '智能录入';
  renderShell('intake', '<b>' + pageTitle + '</b>', '<div class="loading">正在准备' + pageTitle + '…</div>');
  let parsed = null;
  if (editId) {
    try { const r = await api('/api/listings/' + editId); parsed = r.item; }
    catch (e) { if (e.message !== 'unauth') { renderShell('intake', '<b>' + pageTitle + '</b>', '<div class="empty-state"><b>无法编辑</b>' + esc(e.message) + '</div>'); } return; }
    if (seq !== routeSeq) return;
    if (parsed && parsed.can_manage === false) {
    intakeState = { parsed: null, editId: null, files: [], configFile: null };
      renderShell('intake', '<b>无权限编辑</b>', '<div class="empty-state"><b>没有编辑权限</b><p style="color:var(--muted);font-size:12px;line-height:1.8">只有建立人、供需信息来源关联的内部账号和超级管理员可以修改这张供需单。</p><a class="btn btn-sm" href="#/listing/' + editId + '">返回详情</a></div>');
      return;
    }
  }
  await loadDirectory();
  intakeState = { parsed: parsed, editId: editId, files: [], configFile: null };
  const raw = parsed ? (parsed.raw_text || '') : '';
  const html = '<div class="page-head"><div><h1>' + (editId ? '编辑供需单' : '智能录入') + '</h1><p>把微信消息原样贴进来，自动识别型号、数量、主合同金额、原单居间合同、流程与交易强制条件；到货日期和 CX7 / CX8 硬件可人工确认；型号可搜索、可选、可新增，支持多币种与国内外交易地。</p></div><div class="page-actions"><span class="demo-chip">' + (editId ? esc(parsed.code) : '原文 → 字段 → 确认 → 单号') + '</span><a class="btn" href="#/models">型号库</a></div></div>' +
    '<div class="pipeline"><span><b>1</b>粘贴原文</span><span>→</span><span><b>2</b>自动识别</span><span>→</span><span><b>3</b>人工确认</span><span>→</span><span><b>4</b>生成独立编号</span></div>' +
    (editId && parsed ? '<div id="editAttachmentsSection">' + editAttachmentsPanel(parsed) + '</div>' : '') +
    '<div class="intake-grid"><div class="intake-col">' +
    '<section class="panel"><div class="step-title"><span class="step-no">01</span>粘贴原始消息<span class="hint">从微信直接复制，无需整理格式</span></div>' +
    '<textarea id="intakeText" class="message-area" placeholder="例：【出售3】超微 4T 32台 可拆16台 2370+30=2400万 买返 交易流程：主体审核-仓前验不动帐-验货提货，今天可以交易；">' + esc(raw) + '</textarea>' +
    '<div class="input-tip">系统只负责“识别 + 建议”。金额、数量、币种、交易地有歧义时会标黄，人工确认前不入库；原文永久保留。</div>' +
    '<div class="form-actions"><button class="btn btn-dark" id="intakeParseBtn" onclick="parseIntake()">' + icon('sparkles', 14) + ' 开始智能识别</button><span style="font-size:9.5px;color:var(--subtle)">粘贴后按此按钮；识别结果可逐项修改。</span></div>' +
    (!editId ? '<div class="form-section"><div class="form-section-title">附件（可选）</div><div class="quick-price">照片、视频、配置表、PDF / Word / Excel 合同模板；创建后可在详情中预览、下载、补充说明或移除。</div>' +
      '<input id="intakeFiles" type="file" multiple style="margin-top:6px;font-size:10.5px">' +
      '<div id="intakeFileList" class="doc-list"></div></div>' : '') + '</section>' +
    '</div><div class="intake-col" id="intakeResult">' + (parsed ? renderIntakeResult(parsed, editId) : '<div class="empty-state"><b>等待原始消息</b>在左侧粘贴消息后点击「开始智能识别」，这里会显示可编辑的结构化字段。</div>') + '</div></div>';
  document.getElementById('page').innerHTML = html;
  if (parsed) { if (parsed.direction === 'buy') toggleBuyerStructure(); else { syncSupplyType(); syncProductFormFields(); } bindAutoGrowTextareas(document.getElementById('page')); renderInfoSourceHint(); }
  if (editId && parsed) bindEditAttachments(document.getElementById('editAttachmentsSection'));
  const fi = document.getElementById('intakeFiles');
  if (fi) fi.addEventListener('change', e => {
    intakeState.files = Array.from(e.target.files || []);
    document.getElementById('intakeFileList').innerHTML = intakeState.files.map(f => '<div class="file-chip"><b>' + esc(f.name) + '</b><span>' + fileSize(f.size) + '</span><button class="x" onclick="removeIntakeFile(' + intakeState.files.indexOf(f) + ')">' + icon('x', 12) + '</button></div>').join('');
  });
  if (!editId) setTimeout(() => { const t = document.getElementById('intakeText'); if (t) t.focus(); }, 50);
}
function removeIntakeFile(i) {
  intakeState.files.splice(i, 1);
  const fi = document.getElementById('intakeFiles'); if (fi) fi.value = '';
  document.getElementById('intakeFileList').innerHTML = intakeState.files.map(f => '<div class="file-chip"><b>' + esc(f.name) + '</b><span>' + fileSize(f.size) + '</span></div>').join('');
}

/* ------------------------------------------------------------------ */
/* Models                                                              */
/* ------------------------------------------------------------------ */
async function toggleModel(id, active) {
  if ((state.user || {}).role !== 'superadmin') { toast('仅超级管理员可修改 GPU 型号库'); return; }
  try { await api('/api/models/' + id, jsonBody('PATCH', { active: active ? 1 : 0 })); await loadModels(); toast(active ? '型号已启用' : '型号已停用'); showModels(); }
  catch (e) { if (e.message !== 'unauth') toast(e.message); }
}
async function addModel() {
  if ((state.user || {}).role !== 'superadmin') { toast('仅超级管理员可修改 GPU 型号库'); return; }
  const name = (document.getElementById('modelName').value || '').trim();
  if (!name) { toast('请输入型号名称'); return; }
  const aliases = (document.getElementById('modelAliases').value || '').split(/[,，、\n]+/).map(s => s.trim()).filter(Boolean);
  try {
    await api('/api/models', jsonBody('POST', { name, category: document.getElementById('modelCategory').value, unit: document.getElementById('modelUnit').value || '台', aliases }));
    toast('已添加型号：' + name + '，录入与筛选立即可选');
    await loadModels(); showModels();
  } catch (e) { if (e.message !== 'unauth') toast(e.message); }
}
function openModelEdit(id) {
  if ((state.user || {}).role !== 'superadmin') { toast('仅超级管理员可修改 GPU 型号库'); return; }
  const m = state.models.find(x => x.id === id); if (!m) return;
  const cats = ['GPU 服务器', 'GPU 整柜 / 服务器', 'GPU 显卡', '其他'];
  if (!cats.includes(m.category)) cats.push(m.category);
  const opts = (arr, cur) => arr.map(x => '<option value="' + esc(x) + '"' + (x === cur ? ' selected' : '') + '>' + esc(x) + '</option>').join('');
  openModal('<button class="modal-close" onclick="closeModal()" aria-label="关闭">' + icon('x', 18) + '</button>' +
    '<h3>编辑型号 · ' + esc(m.name) + '</h3><div class="ms">可修改品类、可识别别名、默认单位与排序；别名用于录入时自动匹配原文写法。</div>' +
    '<div class="form-inline"><div class="full"><label>品类</label><select id="med-category">' + opts(cats, m.category) + '</select></div>' +
    '<div class="full"><label>可识别别名（逗号 / 顿号分隔）</label><input id="med-aliases" value="' + esc((m.aliases || []).join('、')) + '"></div>' +
    '<div><label>默认单位</label><select id="med-unit">' + opts(['台', '张', '套'], m.unit || '台') + '</select></div>' +
    '<div><label>排序（小的在前）</label><input id="med-sort" type="number" value="' + esc(m.sort_order == null ? 100 : m.sort_order) + '"></div></div>' +
    '<div class="modal-actions"><button class="btn" onclick="closeModal()">取消</button><button class="btn btn-lime" onclick="saveModelEdit(' + id + ')">保存修改</button></div>');
}
async function saveModelEdit(id) {
  if ((state.user || {}).role !== 'superadmin') { toast('仅超级管理员可修改 GPU 型号库'); return; }
  const aliases = (document.getElementById('med-aliases').value || '').split(/[,，、\n]+/).map(s => s.trim()).filter(Boolean);
  const body = { category: document.getElementById('med-category').value, aliases: aliases, unit: document.getElementById('med-unit').value, sort_order: Number(document.getElementById('med-sort').value || 100) };
  try {
    await api('/api/models/' + id, jsonBody('PATCH', body));
    closeModal(); toast('型号已更新'); await loadModels(); showModels();
  } catch (e) { if (e.message !== 'unauth') toast(e.message); }
}
function filterModelRows(q) {
  const s = (q || '').toLowerCase();
  $$('#modelsTable tbody tr').forEach(tr => { tr.style.display = (tr.dataset.search || '').includes(s) ? '' : 'none'; });
}
async function showModels() {
  const seq = ++routeSeq;
  renderShell('models', '<b>GPU 型号库</b>', '<div class="loading">加载型号库…</div>');
  let r;
  try { r = await api('/api/models'); } catch (e) { if (e.message !== 'unauth' && seq === routeSeq) $('#page').innerHTML = '<div class="empty-state"><b>无法加载</b>' + esc(e.message) + '</div>'; return; }
  if (seq !== routeSeq) return;
  state.models = r.items;
  const canEditModels = (state.user || {}).role === 'superadmin';
  const rows = r.items.map(m => '<tr data-search="' + esc((m.name + ' ' + (m.aliases || []).join(' ') + ' ' + m.category).toLowerCase()) + '"><td data-label="型号"><div class="model-name-cell">' + esc(m.name) + '</div></td><td data-label="品类"><span class="badge ' + (/显卡/.test(m.category) ? 'b-warn' : /整柜/.test(m.category) ? 'b-ok' : 'b-blue') + '">' + esc(m.category) + '</span></td>' +
    '<td data-label="别名 / 原文"><div class="alias-cell">' + esc((m.aliases || []).join(' · ') || '—') + '</div></td><td data-label="默认单位">' + esc(m.unit || '台') + '</td><td data-label="关联供需"><span class="usage">' + (m.usage_count || 0) + '</span></td>' +
    '<td data-label="操作 / 启用" style="white-space:nowrap">' + (canEditModels
      ? '<button class="btn btn-sm" onclick="openModelEdit(' + m.id + ')">编辑</button> <button class="toggle' + (m.active ? ' on' : '') + '" onclick="toggleModel(' + m.id + ',' + (m.active ? 'false' : 'true') + ')" title="启用 / 停用"></button>'
      : '<span class="readonly-badge">' + (m.active ? '启用中' : '已停用') + ' · 只读</span>') + '</td></tr>').join('');
  $('#page').innerHTML = '<div class="page-head"><div><h1>GPU 型号库</h1><p>不局限于 B300：<b>B300 / GB300 / H200 / 5090 涡轮卡 / PRO 6000 ...</b> 都可以选择。' + (canEditModels ? '超级管理员可新增、编辑与启停型号。' : 'GPU 型号库仅超级管理员可修改，当前账号只读使用。') + '</p></div>' +
    '<div class="page-actions"><input class="input" id="modelSearch" style="width:190px" placeholder="搜索型号 / 别名 / 品类" oninput="filterModelRows(this.value)"><span class="demo-chip">已启用 ' + r.items.filter(x => x.active).length + ' 个常用型号</span></div></div>' +
    '<div class="model-layout"><div class="table-wrap"><table class="data-table" id="modelsTable"><thead><tr><th>型号</th><th>品类</th><th>可识别别名 / 原文写法</th><th>默认单位</th><th>关联供需</th><th>操作 / 启用</th></tr></thead><tbody>' + rows + '</tbody></table>' +
    '<div style="padding:10px 13px;font-size:10px;color:var(--subtle);border-top:1px solid #eef2ee">' + (canEditModels ? '其他型号：H800、A100、RTX 4090 等也可随时添加；停用只影响新的录入，历史供需单不变。' : '仅超级管理员可新增、编辑或停用型号；如缺型号请联系超级管理员维护。') + '</div></div>' +
    (canEditModels ? '<div><section class="panel" style="margin-bottom:12px"><h2 class="card-title">快速新增型号</h2><p class="card-desc">保存后立刻在录入、筛选、匹配里可选；仅超级管理员可维护标准型号库。</p>' +
    '<div class="form-inline"><div><label>型号名称 *</label><input id="modelName" placeholder="例：PRO 6000"></div><div><label>品类</label><select id="modelCategory"><option>GPU 服务器</option><option>GPU 整柜 / 服务器</option><option>GPU 显卡</option><option>其他</option></select></div>' +
    '<div class="full"><label>可识别别名（逗号分隔）</label><input id="modelAliases" placeholder="pro6000, RTX PRO 6000"></div>' +
    '<div><label>默认单位</label><select id="modelUnit"><option>台</option><option>张</option><option>套</option></select></div></div>' +
    '<button class="model-add" onclick="addModel()">' + icon('plus', 14) + ' 保存并启用型号</button></section>' +
    '<section class="panel"><h2 class="card-title">录入 / 筛选时的型号选择器</h2><p class="card-desc">智能录入中的“GPU 型号”是搜索式下拉，可直接选现有型号；找不到就新增，新增后所有端立即可用。</p>' +
    '<div class="alias-cell">当前常用：' + esc(r.items.filter(x => x.active).slice(0, 8).map(x => x.name).join(' / ')) + '</div></section></div>'
      : '<div><section class="panel"><h2 class="card-title">只读权限</h2><p class="card-desc">只有超级管理员可以修改 GPU 型号库、别名、默认单位与启停状态；其他账号仍可在录入和筛选时选择启用型号。</p><div class="alias-cell">当前常用：' + esc(r.items.filter(x => x.active).slice(0, 8).map(x => x.name).join(' / ')) + '</div></section></div>') +
    '</div>' +
    '<div class="page-note">GPU Computing Server-BidMart · GPU 型号库</div>';
}

/* ------------------------------------------------------------------ */
/* Matches                                                             */
/* ------------------------------------------------------------------ */
/* ------------------------------------------------------------------ */
/* Accounts · highest administrator only                               */
/* ------------------------------------------------------------------ */
let accountsCache = [];
const ACCOUNT_ROLE_LABEL = { superadmin: '超级管理员', admin: '管理员', manager: '主管', sales: '业务员', finance: '财务' };

function accountRoleOptions(current) {
  return ['admin', 'manager', 'sales', 'finance'].map(k =>
    '<option value="' + k + '"' + (k === current ? ' selected' : '') + '>' + ACCOUNT_ROLE_LABEL[k] + '</option>'
  ).join('');
}

async function showAccounts() {
  const seq = ++routeSeq;
  if ((state.user || {}).role !== 'superadmin') {
    renderShell('about', '<b>账号管理</b>', '<div class="empty-state"><b>无权限</b>只有最高管理员可以管理账号。</div>');
    return;
  }
  renderShell('accounts', '<b>账号管理</b>', '<div class="loading">加载账号…</div>');
  let r;
  try { r = await api('/api/admin/users'); }
  catch (e) {
    if (e.message !== 'unauth' && seq === routeSeq) $('#page').innerHTML = '<div class="empty-state"><b>无法加载账号</b>' + esc(e.message) + '</div>';
    return;
  }
  if (seq !== routeSeq) return;
  accountsCache = r.items || [];
  const me = state.user || {};
  const rows = accountsCache.map(u =>
    '<tr><td data-label="登录手机号"><span class="id-code">' + esc(u.phone) + '</span></td>' +
    '<td data-label="显示名称"><b>' + esc(u.display_name) + '</b>' + (u.id === me.id ? ' <span class="badge b-ok">当前登录</span>' : '') + '</td>' +
    '<td data-label="角色"><span class="badge ' + (u.role === 'superadmin' ? 'b-warn' : u.role === 'admin' ? 'b-blue' : 'b-neutral') + '">' + esc(ACCOUNT_ROLE_LABEL[u.role] || u.role) + '</span></td>' +
    '<td data-label="状态">' + (u.is_active ? '<span class="badge b-ok">启用</span>' : '<span class="badge b-neutral">已停用</span>') + '</td>' +
    '<td data-label="最近登录">' + esc(u.last_login_at ? u.last_login_at.slice(0, 16) : '尚未登录') + '</td>' +
    '<td data-label="操作" style="white-space:nowrap"><button class="btn btn-sm" onclick="openAccountEdit(' + u.id + ')">编辑</button></td></tr>'
  ).join('');
  const roleOptions = (r.roles || []).map(x => '<option value="' + esc(x.value) + '">' + esc(x.label) + '</option>').join('');
  $('#page').innerHTML = '<div class="page-head"><div><h1>账号管理</h1><p>登录账号统一为 <b>11 位手机号</b>；登录后的显示名称由最高管理员在后台设定，保存后立即生效。</p></div>' +
    '<div class="page-actions"><span class="demo-chip">' + accountsCache.length + ' 个账号</span></div></div>' +
    '<div class="table-wrap"><table class="data-table"><thead><tr><th>登录手机号</th><th>显示名称</th><th>角色</th><th>状态</th><th>最近登录</th><th>操作</th></tr></thead><tbody>' + rows + '</tbody></table>' +
    '<div style="padding:10px 13px;font-size:10px;color:var(--subtle);border-top:1px solid #eef2ee">手机号创建后不可修改。显示名称修改后会立即同步到该账号登录后的侧栏、顶栏和详情页；当前最高管理员账号不能停用或降级。</div></div>' +
    '<section class="panel" style="margin-top:12px"><h2 class="card-title">新建账号</h2><p class="card-desc">登录名为 11 位手机号，初始密码至少 8 位；显示名称可随时在列表中编辑。</p>' +
    '<div class="form-inline"><div><label>手机号 *</label><input id="newAccPhone" type="tel" inputmode="numeric" maxlength="11" placeholder="11 位手机号"></div>' +
    '<div><label>显示名称 *</label><input id="newAccName" maxlength="32" placeholder="例如：张三"></div>' +
    '<div><label>初始密码 *</label><input id="newAccPass" type="password" autocomplete="new-password" placeholder="至少 8 位"></div>' +
    '<div><label>角色</label><select id="newAccRole">' + roleOptions + '</select></div></div>' +
    '<button class="model-add" onclick="addAccount()">' + icon('plus', 14) + ' 创建账号</button></section>' +
    '<div class="page-note">超级管理员：账号管理与 App 更新发布 · 管理员：App 更新发布 · 主管／业务员／财务：业务功能</div>';
}

function openAccountEdit(id) {
  const u = accountsCache.find(x => x.id === id); if (!u) return;
  const isSuper = u.role === 'superadmin';
  const roleField = isSuper
    ? '<input value="超级管理员" disabled>'
    : '<select id="accRole">' + accountRoleOptions(u.role) + '</select>';
  const statusField = isSuper
    ? '<input value="启用 · 最高权限不可停用" disabled>'
    : '<select id="accStatus"><option value="1"' + (u.is_active ? ' selected' : '') + '>启用</option><option value="0"' + (!u.is_active ? ' selected' : '') + '>停用</option></select>';
  openModal('<button class="modal-close" onclick="closeModal()" aria-label="关闭">' + icon('x', 18) + '</button>' +
    '<h3>编辑账号</h3><div class="ms">手机号是登录账号，创建后不可修改。显示名称保存后，该账号登录看到的名称会立即更新。</div>' +
    '<div class="form-inline"><div><label>手机号</label><input value="' + esc(u.phone) + '" disabled></div>' +
    '<div><label>显示名称</label><input id="accName" maxlength="32" value="' + esc(u.display_name) + '"></div>' +
    '<div><label>角色</label>' + roleField + '</div><div><label>状态</label>' + statusField + '</div>' +
    '<div class="full"><label>重设密码（留空则不修改）</label><input id="accPass" type="password" autocomplete="new-password" placeholder="至少 8 位"></div></div>' +
    '<div class="modal-actions"><button class="btn" onclick="closeModal()">取消</button><button class="btn btn-lime" onclick="saveAccountEdit(' + id + ')">保存修改</button></div>');
}

async function saveAccountEdit(id) {
  const u = accountsCache.find(x => x.id === id); if (!u) return;
  const name = (document.getElementById('accName').value || '').trim();
  if (!name) { toast('显示名称不能为空'); return; }
  const body = { display_name: name };
  if (u.role !== 'superadmin') {
    const roleEl = document.getElementById('accRole'); if (roleEl) body.role = roleEl.value;
    const statusEl = document.getElementById('accStatus'); if (statusEl) body.is_active = statusEl.value === '1';
  }
  const pwd = document.getElementById('accPass').value || '';
  if (pwd && pwd.length < 8) { toast('新密码至少 8 位'); return; }
  if (pwd) body.password = pwd;
  try {
    const res = await api('/api/admin/users/' + id, jsonBody('PATCH', body));
    if ((state.user || {}).id === id && res.user) state.user.display_name = res.user.display_name;
    closeModal(); toast('账号已更新，显示名称立即生效'); await showAccounts();
  } catch (e) { if (e.message !== 'unauth') toast(e.message); }
}

async function addAccount() {
  const phone = (document.getElementById('newAccPhone').value || '').replace(/\D/g, '');
  const name = (document.getElementById('newAccName').value || '').trim();
  const password = document.getElementById('newAccPass').value || '';
  const role = document.getElementById('newAccRole').value;
  if (!/^1[3-9]\d{9}$/.test(phone)) { toast('请输入正确的 11 位手机号'); return; }
  if (!name) { toast('显示名称不能为空'); return; }
  if (password.length < 8) { toast('初始密码至少 8 位'); return; }
  try {
    await api('/api/admin/users', jsonBody('POST', { phone: phone, display_name: name, password: password, role: role }));
    toast('账号已创建：' + phone + ' · ' + name); await showAccounts();
  } catch (e) { if (e.message !== 'unauth') toast(e.message); }
}

/* ------------------------------------------------------------------ */
/* Matches                                                             */
/* ------------------------------------------------------------------ */
function matchSide(l, dir) {
  const sched = tradeDateSummary(l);
  return '<div class="match-side"><div class="dir">' + (DIR_LABEL[l.direction] || '') + ' · ' + esc(l.code) + '</div><h4><a href="#/listing/' + l.id + '">' + esc(modelTitle(l)) + '</a></h4>' +
    '<p>' + esc(qtyText(l)) + ' · ' + esc(moneyText(l.main_money)) + '<br>' + esc(tradeLoc(l)) + (sched ? ' · ' + esc(sched) : '') + '</p></div>';
}
async function showMatches() {
  const seq = ++routeSeq;
  renderShell('matches', '<b>智能匹配</b>', '<div class="loading">计算候选匹配…</div>');
  let r;
  try { r = await api('/api/matches'); } catch (e) { if (e.message !== 'unauth' && seq === routeSeq) $('#page').innerHTML = '<div class="empty-state"><b>加载失败</b>' + esc(e.message) + '</div>'; return; }
  if (seq !== routeSeq) return;
  const items = r.items || [];
  const cards = items.map(m => '<div class="match-card"><div class="big-score"><b>' + m.score + '</b><span>匹配度</span></div><div>' +
    '<div class="match-pair">' + matchSide(m.supply) + '<div class="match-arrow">' + icon('arrowRight', 20) + '</div>' + matchSide(m.demand) + '</div>' +
    '<div class="reason-list">' + (m.reasons || []).map(x => '<span>' + esc(x) + '</span>').join('') + (m.watchouts || []).map(x => '<span class="warn">' + esc(x) + '</span>').join('') + '</div></div></div>').join('');
  $('#page').innerHTML = '<div class="page-head"><div><h1>智能匹配</h1><p>采购需求 ↔ 出售供给的候选匹配，按匹配度排序；匹配只是建议，需人工确认。</p></div><div class="page-actions"><span class="demo-chip">共 ' + items.length + ' 组候选</span></div></div>' +
    '<div class="insight-strip"><span style="display:inline-flex;height:21px;align-items:center;padding:0 7px;border-radius:5px;background:#e6f3bf;font-size:9px;font-weight:700">匹配规则</span><span>型号一致（30）＋ 数量区间交集（25）＋ 价格/币种（18）＋ 居间费承担方一致（10）＋ 交易地（5）＋ 共同交易强制条件（5）等；跨币种不自动比价。</span></div>' +
    '<div style="margin-top:14px">' + (cards || '<div class="empty-state"><b>暂未发现候选匹配</b>录入更多采购 / 出售供需后，系统会自动计算。</div>') + '</div>' +
    '<div class="page-note">匹配度仅供业务参考，不构成交易建议</div>';
}

/* ------------------------------------------------------------------ */
/* Files                                                               */
/* ------------------------------------------------------------------ */
async function showFiles() {
  const seq = ++routeSeq;
  renderShell('files', '<b>文件库</b>', '<div class="loading">加载文件库…</div>');
  let r;
  try { r = await api('/api/files'); } catch (e) { if (e.message !== 'unauth' && seq === routeSeq) $('#page').innerHTML = '<div class="empty-state"><b>加载失败</b>' + esc(e.message) + '</div>'; return; }
  if (seq !== routeSeq) return;
  const rows = (r.items || []).map(f => {
    const ext = (f.filename.split('.').pop() || 'FILE').toUpperCase();
    return '<tr><td data-label="文件"><div class="file-cell"><span class="fileico ' + esc(f.kind) + '">' + esc(ext.slice(0, 4)) + '</span><div class="file-main"><b>' + esc(f.filename) + '</b><div class="file-desc' + (f.description ? '' : ' empty') + '"><span>说明</span>' + esc(f.description || '尚未填写说明') + '</div></div></div></td><td data-label="关联供需"><a href="#/listing/' + f.listing_id + '"><span class="id-code">' + esc(f.listing_code) + '</span> ' + esc(f.listing_title) + '</a></td><td data-label="类型">' + esc(f.kind === 'image' ? '图片' : f.kind === 'video' ? '视频' : '文档') + '</td><td data-label="大小">' + esc(fileSize(f.size)) + '</td><td data-label="上传时间">' + timeShort(f.created_at) + '</td>' +
      '<td data-label="操作" style="white-space:nowrap"><button class="btn btn-sm" onclick="openAttachmentPreview(' + Number(f.id) + ')">预览</button> <a class="btn btn-sm btn-dark" href="' + esc(f.download_url) + '">' + icon('download', 12) + ' 下载</a></td></tr>';
  }).join('');
  $('#page').innerHTML = '<div class="page-head"><div><h1>文件库</h1><p>图片、视频、配置表、合同模板文档按供需单归档；支持在线预览与下载原件。</p></div><div class="page-actions"><span class="demo-chip">' + (r.total || 0) + ' 个文件</span></div></div>' +
    '<div class="table-wrap file-table" style="margin-top:16px"><table class="data-table"><thead><tr><th>文件</th><th>关联供需</th><th>类型</th><th>大小</th><th>上传时间</th><th>操作</th></tr></thead><tbody>' + (rows || '<tr><td colspan="6" style="text-align:center;padding:30px;color:var(--muted)">还没有附件。在供需详情页添加照片、视频、合同模板后会出现在这里。</td></tr>') + '</tbody></table></div>' +
    '<div class="page-note">下载原件保留原文件名与格式；下载和服务下载动作都会记录。</div>';
}

/* ------------------------------------------------------------------ */
/* About / developer                                                   */
/* ------------------------------------------------------------------ */
/* ------------------------------------------------------------------ */
/* Admin deletion management                                           */
/* ------------------------------------------------------------------ */
let deletionCache = [];
function deletionCanAdmin() { return ['superadmin', 'admin'].includes((state.user || {}).role); }
async function showDeletions() {
  const seq = ++routeSeq;
  if (!deletionCanAdmin()) {
    renderShell('about', '<b>删除管理</b>', '<div class="empty-state"><b>无权限</b>只有管理员可以访问删除管理页。</div>');
    return;
  }
  renderShell('deletions', '<b>删除管理</b>', '<div class="loading">正在加载待删除供需单…</div>');
  let r, dash;
  try { [r, dash] = await Promise.all([api('/api/admin/deletions'), api('/api/dashboard')]); }
  catch (e) { if (e.message !== 'unauth' && seq === routeSeq) $('#page').innerHTML = '<div class="empty-state"><b>无法加载</b>' + esc(e.message) + '</div>'; return; }
  if (seq !== routeSeq) return;
  state.dashboard = dash;
  deletionCache = r.items || [];
  const rows = deletionCache.map(d => '<tr>' +
    '<td data-label="待删除供需单"><div class="deletion-code">' + esc(d.code) + '</div><div class="deletion-title">' + esc(d.title || '未命名供需单') + '</div></td>' +
    '<td data-label="发布人 / 移除人"><div>' + esc(d.owner_name || '未知') + '</div><div class="deletion-sub">移除人：' + esc(d.deleted_by_name || '未知') + '</div></td>' +
    '<td data-label="移除时间"><div class="deletion-sub">' + esc((d.deleted_at || '').slice(0, 16) || '—') + '</div><div class="deletion-sub">创建于 ' + esc((d.created_at || '').slice(0, 10)) + '</div></td>' +
    '<td data-label="彻底清除范围"><div class="del-impact"><span>附件 ' + Number(d.attachments || 0) + '</span><span>磁盘文件 ' + Number(d.files || 0) + '</span><span>分享 ' + Number(d.shares || 0) + '</span><span>审计 ' + Number(d.audit_logs || 0) + '</span></div></td>' +
    '<td data-label="管理员操作" style="white-space:nowrap"><div class="deletion-actions"><button class="btn btn-sm" onclick="restoreDeletion(' + Number(d.id) + ')">恢复显示</button><button class="btn btn-sm danger" onclick="openPurgeFlow(' + Number(d.id) + ')">' + icon('trash', 12) + ' 彻底删除</button></div></td></tr>').join('');
  $('#page').innerHTML = '<div class="page-head"><div><h1>删除管理</h1><p>用户点击删除后，供需单只是从前台隐藏，附件、分享和全部数据仍保留。管理员必须核对影响范围并完成二次确认，系统才会物理清除所有数据，删除后不可恢复。</p></div>' +
    '<div class="page-actions"><span class="demo-chip">待处理 ' + deletionCache.length + ' 条</span></div></div>' +
    '<div class="deletion-policy"><b>两阶段删除规则</b><span>① 用户删除：仅隐藏并进入本页；② 管理员核验：可恢复显示，或输入完整编号二次确认后彻底清除供需单、附件行与磁盘文件、分享记录、关联审计。只有管理员完成第二步才会真正删除。</span></div>' +
    (rows ? '<div class="table-wrap deletion-table" style="margin-top:13px"><table class="data-table"><thead><tr><th>待删除供需单</th><th>发布人 / 移除人</th><th>移除时间</th><th>彻底清除范围</th><th>管理员操作</th></tr></thead><tbody>' + rows + '</tbody></table></div>'
      : '<div class="empty-state" style="margin-top:16px"><b>暂无待处理的删除申请</b>用户在自己发布的供需单详情中点击「删除供需单」后，会出现在这里等待管理员处理。</div>') +
    '<div class="page-note">管理员：' + esc((state.user || {}).display_name || '') + ' · 每次最终清除都要求输入准确编号并再次确认</div>';
}
async function restoreDeletion(id) {
  const d = deletionCache.find(x => x.id === id); if (!d) return;
  if (!confirm('确认恢复 ' + d.code + ' 显示吗？\n恢复后该供需单会重新出现在盘面，附件、分享与历史数据保持不变。')) return;
  try { await api('/api/admin/deletions/' + id + '/restore', jsonBody('POST', {})); toast('已恢复显示：' + d.code); await showDeletions(); }
  catch (e) { if (e.message !== 'unauth') toast(e.message); }
}
function openPurgeFlow(id) {
  const d = deletionCache.find(x => x.id === id); if (!d) return;
  openModal('<button class="modal-close" onclick="closeModal()" aria-label="关闭">' + icon('x', 18) + '</button>' +
    '<h3>彻底删除 · 第一步确认</h3><div class="ms">' + esc(d.code) + ' · ' + esc(d.title || '') + '　这是一次不可恢复的物理删除操作。</div>' +
    '<div class="purge-summary"><div><span>发布人</span><b>' + esc(d.owner_name || '—') + '</b></div><div><span>移除人</span><b>' + esc(d.deleted_by_name || '—') + '</b></div><div><span>移除时间</span><b>' + esc((d.deleted_at || '').slice(0, 16)) + '</b></div></div>' +
    '<div class="purge-impact"><div><b>' + Number(d.attachments || 0) + '</b><span>附件记录</span></div><div><b>' + Number(d.files || 0) + '</b><span>磁盘原件</span></div><div><b>' + Number(d.shares || 0) + '</b><span>分享链接</span></div><div><b>' + Number(d.audit_logs || 0) + '</b><span>关联审计</span></div></div>' +
    '<div class="purge-warning"><b>将永久删除且无法恢复：</b>供需单整行记录、全部附件记录与服务器磁盘文件、所有用户生成的分享链接及二维码、该供需单关联的创建/编辑/附件/分享/审计记录。</div>' +
    '<div class="modal-actions"><button class="btn" onclick="closeModal()">取消</button><button class="btn danger" onclick="openPurgeSecond(' + Number(id) + ')">下一步：输入编号二次确认 →</button></div>');
}
function openPurgeSecond(id) {
  const d = deletionCache.find(x => x.id === id); if (!d) return;
  openModal('<button class="modal-close" onclick="closeModal()" aria-label="关闭">' + icon('x', 18) + '</button>' +
    '<h3>二次确认 · 最终彻底删除</h3><div class="ms">这是最后一步。系统将永久清除 ' + esc(d.code) + ' 及其全部附件文件、分享与关联数据，无法撤销。</div>' +
    '<div class="form-field"><label>请输入完整供需单编号以确认 <span class="purge-code">' + esc(d.code) + '</span></label><input id="purge-confirm" autocomplete="off" autocapitalize="characters" spellcheck="false" placeholder="请输入上方完整编号"></div>' +
    '<div class="purge-warning" style="margin-top:10px"><b>管理员二次确认</b>系统会再次校验编号；未匹配时不能执行删除，数据不会发生变化。</div>' +
    '<div class="modal-actions"><button class="btn" onclick="openPurgeFlow(' + Number(id) + ')">← 返回上一步</button><button class="btn danger" id="purge-final" disabled onclick="confirmPurge(' + Number(id) + ')">' + icon('trash', 13) + ' 最终彻底删除（不可恢复）</button></div>');
  const inp = document.getElementById('purge-confirm'); const btn = document.getElementById('purge-final');
  if (inp && btn) {
    inp.addEventListener('input', () => { btn.disabled = inp.value.trim().toUpperCase() !== d.code.toUpperCase(); });
    setTimeout(() => inp.focus(), 40);
  }
}
async function confirmPurge(id) {
  const d = deletionCache.find(x => x.id === id); if (!d) return;
  const inp = document.getElementById('purge-confirm'); const btn = document.getElementById('purge-final');
  const confirmCode = (inp ? inp.value : '').trim();
  if (confirmCode.toUpperCase() !== d.code.toUpperCase()) { toast('请输入准确的供需单编号进行二次确认'); return; }
  if (btn) { btn.disabled = true; btn.textContent = '正在彻底清除…'; }
  try {
    const r = await api('/api/admin/deletions/' + id + '/purge', jsonBody('POST', { confirm: confirmCode }));
    closeModal(); toast(r.message || '供需单及全部关联数据已彻底删除，无法恢复'); await showDeletions();
  } catch (e) { if (e.message !== 'unauth') toast(e.message); if (btn) { btn.disabled = false; btn.innerHTML = '最终彻底删除（不可恢复）'; } }
}

/* ------------------------------------------------------------------ */
/* Admin share trace records                                           */
/* ------------------------------------------------------------------ */
let shareTraceCache = [];
let shareTraceQuery = '';
let shareTraceStatus = '';
const SHARE_TRACE_STATUS_LABEL = { active: '有效', revoked: '已撤销', expired: '已过期' };
async function showShareTraces() {
  const seq = ++routeSeq;
  if (!deletionCanAdmin()) {
    renderShell('about', '<b>分享追溯</b>', '<div class="empty-state"><b>无权限</b>只有管理员可以查看全部分享追溯记录。</div>');
    return;
  }
  renderShell('shareTraces', '<b>分享追溯</b>', '<div class="loading">正在加载分享追溯记录…</div>');
  const qs = new URLSearchParams();
  if (shareTraceQuery) qs.set('q', shareTraceQuery);
  if (shareTraceStatus) qs.set('status', shareTraceStatus);
  let r, dash;
  try { [r, dash] = await Promise.all([api('/api/admin/shares?' + qs.toString()), api('/api/dashboard')]); }
  catch (e) { if (e.message !== 'unauth' && seq === routeSeq) $('#page').innerHTML = '<div class="empty-state"><b>无法加载</b>' + esc(e.message) + '</div>'; return; }
  if (seq !== routeSeq) return;
  state.dashboard = dash;
  shareTraceCache = r.items || [];
  const sum = r.summary || {};
  const statusClass = { active: 'b-ok', revoked: 'b-neutral', expired: 'b-warn' };
  const quoteTraceCell = x => {
    if (x.is_legacy) return '<div class="trace-quote-mode legacy">历史通用分享</div><div class="trace-sub">升级前链接 · 未记录额外居间</div>';
    const hasBase = (x.base_commission_money || []).length > 0;
    const mode = x.price_mode === 'buy_split' ? '买返 · 居间合同分别列明' : x.price_mode === 'sell_merged' ? (hasBase ? '卖返 · 合并居间金额' : '卖返 · 并入主合同') : x.price_mode === 'sell_capped' ? '卖价可返 · 上限分摊' : '客户报价';
    const extra = (x.extra_commission_money || []).length ? moneyText(x.extra_commission_money) : '无额外居间';
    const base = (x.base_commission_money || []).length ? moneyText(x.base_commission_money) : '原单无居间';
    let internal = '额外居间：' + esc(extra) + ' · ' + (x.allow_download ? '附件预览/下载手动开启' : '附件预览/下载默认关闭');
    if (x.price_mode === 'sell_merged' && (x.extra_commission_money || []).length) {
      internal = hasBase
        ? '内部拆分：原单 ' + esc(base) + ' + 额外 ' + esc(extra) + ' → 对外合并；' + internal
        : '内部处理：原主合同 + 额外 ' + esc(extra) + ' → 对外并入主合同（客户不显示单独居间金额）；' + internal;
    }
    if (x.price_mode === 'sell_capped') {
      const cap = x.pricing && x.pricing.rebate_cap_money && x.pricing.rebate_cap_money[0];
      const merged = x.pricing && x.pricing.main_merged;
      internal = '卖价可返上限：' + (cap ? esc(moneyText([cap]) + '/' + (x.pricing.rebate_cap_unit || '套')) : '未设置') + ' · 主合同' + (merged ? '已并入上限内部分' : '未变更') + ' · ' + internal;
    }
    return '<div class="trace-quote-mode ' + esc(x.price_mode) + '">' + esc(mode) + '</div><div class="trace-quote-buyer">买家：' + esc(x.buyer_label || '未填写') + '</div><div class="trace-quote-formula">' + esc(x.formula_text || '—') + '</div><div class="trace-sub">' + internal + '</div>';
  };
  const rows = shareTraceCache.map((x, i) => '<tr>' +
    '<td data-label="追溯码 / Token"><div class="trace-code-cell">' + esc(x.trace_code || '') + '</div><div class="trace-token">' + esc(x.token || '') + '</div></td>' +
    '<td data-label="分享人 / 手机号"><div class="trace-name">' + esc(x.sharer_name || '未知') + '</div><div class="trace-sub">' + esc(x.sharer_phone || x.sharer_phone_masked || '—') + '</div></td>' +
    '<td data-label="分享的供需单">' + (x.listing_id && !x.listing_deleted ? '<a href="#/listing/' + Number(x.listing_id) + '"><div class="trace-listing-code">' + esc(x.listing_code || '') + '</div><div class="trace-sub">' + esc(x.listing_title || '') + '</div></a>' : '<div class="trace-listing-code">' + esc(x.listing_code || '—') + '</div><div class="trace-sub">' + esc(x.listing_title || '—') + '</div>') + (x.listing_deleted ? ' <span class="badge b-warn">供需单已隐藏</span>' : '') + (x.listing_share_blocked ? ' <span class="badge b-warn">分享已强制关闭</span>' : '') + (x.listing_id ? (x.listing_share_blocked ? '<div><button class="trace-force-btn release" onclick="openReleaseShare(' + Number(x.listing_id) + ')">解除强制关闭</button></div>' : '<div><button class="trace-force-btn" onclick="openForceCloseShare(' + Number(x.listing_id) + ')">强制关闭此单分享</button></div>') : '') + '</td>' +
    '<td data-label="报价对象 / 居间口径">' + quoteTraceCell(x) + '</td>' +
    '<td data-label="链接状态"><span class="badge ' + (statusClass[x.status] || 'b-neutral') + '">' + esc(SHARE_TRACE_STATUS_LABEL[x.status] || x.status || '') + '</span>' + (x.listing_share_blocked ? '<div class="trace-force-note">管理员强制关闭</div>' : '') + '</td>' +
    '<td data-label="访问次数"><span class="trace-views">' + Number(x.view_count || 0) + '</span></td>' +
    '<td data-label="分享时间 / 到期"><div class="trace-time">' + esc((x.created_at || '').slice(0, 16) || '—') + '</div><div class="trace-sub">' + (x.expires_at ? '到期 ' + esc(x.expires_at.slice(0, 16)) : '不自动过期') + '</div></td>' +
    '<td data-label="操作" style="white-space:nowrap"><div class="trace-actions"><a class="btn btn-sm" href="' + esc(x.url || ('/s/' + (x.token || ''))) + '" target="_blank" rel="noopener">打开 H5</a><button class="btn btn-sm" onclick="copyShareTraceLink(' + i + ')">复制链接</button></div></td></tr>').join('');
  const statusChip = (value, label) => '<button class="chip-btn' + (shareTraceStatus === value ? ' on' : '') + '" onclick="setShareTraceStatus(\'' + value + '\')">' + label + '</button>';
  $('#page').innerHTML = '<div class="page-head"><div><h1>分享追溯</h1><p>这里汇总所有登录用户的分享链接记录。对外 H5 与每份导出 PDF 的责任水印/页脚都带有追溯码，管理员可按追溯码、分享人、手机号或供需单号反查责任人。</p></div>' +
    '<div class="page-actions"><span class="demo-chip">共 ' + Number(sum.total || 0) + ' 条记录</span></div></div>' +
    '<div class="trace-stats">' +
      '<div class="trace-stat"><span>全部分享</span><b>' + Number(sum.total || 0) + '</b><small>条链接记录</small></div>' +
      '<div class="trace-stat active"><span>当前有效</span><b>' + Number(sum.active || 0) + '</b><small>可正常打开</small></div>' +
      '<div class="trace-stat revoked"><span>已撤销</span><b>' + Number(sum.revoked || 0) + '</b><small>已失效留痕</small></div>' +
      '<div class="trace-stat expired"><span>已过期</span><b>' + Number(sum.expired || 0) + '</b><small>到期失效留痕</small></div>' +
      '<div class="trace-stat views"><span>累计访问</span><b>' + Number(sum.views || 0) + '</b><small>全部 H5 打开次数</small></div>' +
      '<div class="trace-stat blocked"><span>强制关闭单数</span><b>' + Number(sum.blocked_listings || 0) + '</b><small>整单禁止分享</small></div>' +
    '</div>' +
    '<div class="trace-toolbar"><div class="trace-search"><span class="filter-search-ico">' + icon('search', 16) + '</span><input id="shareTraceSearch" value="' + esc(shareTraceQuery) + '" placeholder="搜索追溯码 / 分享人 / 手机号 / 买家备注 / 供需单编号" onkeydown="if(event.key===\'Enter\'){event.preventDefault();applyShareTraceSearch();}"><button class="btn btn-sm btn-dark" onclick="applyShareTraceSearch()">查询</button></div>' +
      '<div class="trace-status-chips"><span>状态</span>' + statusChip('', '全部') + statusChip('active', '有效') + statusChip('revoked', '已撤销') + statusChip('expired', '已过期') + '<button class="trace-clear" onclick="clearShareTraceFilters()">清除条件</button></div></div>' +
    (rows ? '<div class="table-wrap trace-table"><table class="data-table"><thead><tr><th>追溯码 / Token</th><th>分享人 / 手机号</th><th>分享的供需单</th><th>报价对象 / 居间口径</th><th>链接状态</th><th>访问</th><th>分享时间 / 到期</th><th>操作</th></tr></thead><tbody>' + rows + '</tbody></table></div>'
      : '<div class="empty-state" style="margin-top:14px"><b>没有匹配的分享记录</b>可尝试清空关键词或切换状态筛选。</div>') +
    '<div class="page-note">当前查询：' + (shareTraceQuery ? '关键词「' + esc(shareTraceQuery) + '」 · ' : '') + (shareTraceStatus ? SHARE_TRACE_STATUS_LABEL[shareTraceStatus] : '全部状态') + ' · 管理员 ' + esc((state.user || {}).display_name || '') + '</div>';
}
function applyShareTraceSearch() {
  const el = document.getElementById('shareTraceSearch'); shareTraceQuery = el ? el.value.trim() : ''; showShareTraces();
}
function setShareTraceStatus(status) { shareTraceStatus = status; showShareTraces(); }
function clearShareTraceFilters() { shareTraceQuery = ''; shareTraceStatus = ''; showShareTraces(); }
async function copyShareTraceLink(index) {
  const x = shareTraceCache[index]; if (!x) return;
  try { await copyText(location.origin + (x.url || ('/s/' + x.token))); toast('分享链接已复制 · 追溯码 ' + (x.trace_code || '')); }
  catch (e) { toast('复制失败，请点击链接打开后复制'); }
}
function openForceCloseShare(lid) {
  const related = shareTraceCache.filter(x => x.listing_id === lid);
  const first = related[0];
  if (!first) return;
  const activeCount = related.filter(x => x.status === 'active').length;
  openModal('<button class="modal-close" onclick="closeModal()" aria-label="关闭">' + icon('x', 18) + '</button>' +
    '<h3>强制关闭供需单分享</h3><div class="ms">' + esc(first.listing_code || '') + ' · ' + esc(first.listing_title || '') + '　将关闭这条供需单的<b>全部分享</b>，不只是当前一条记录。</div>' +
    '<div class="purge-summary"><div><span>分享记录</span><b>' + related.length + ' 条</b></div><div><span>当前可访问</span><b>' + activeCount + ' 条</b></div><div><span>关联分享人</span><b>' + new Set(related.map(x => x.sharer_name)).size + ' 人</b></div></div>' +
    '<div class="purge-warning"><b>关闭后将立即生效</b>该供需单的所有 H5 链接、二维码和分享 PDF 链接都会失效（访客看到“分享链接已关闭”）；用户不能自行重新开启，必须由管理员在「分享追溯」中解除强制关闭后才能重新生成。历史分享记录与审计保留用于追溯。</div>' +
    '<div class="modal-actions"><button class="btn" onclick="closeModal()">取消</button><button class="btn danger" id="forceCloseShareSubmit" onclick="submitForceCloseShare(' + Number(lid) + ')">' + icon('shield', 14) + ' 确认强制关闭该单全部分享</button></div>');
}
async function submitForceCloseShare(lid) {
  const btn = document.getElementById('forceCloseShareSubmit'); if (btn) { btn.disabled = true; btn.textContent = '正在强制关闭…'; }
  try {
    const r = await api('/api/admin/shares/listing/' + lid + '/force-close', jsonBody('POST', {}));
    closeModal(); toast(r.message || '已强制关闭该供需单的全部分享');
    await showShareTraces();
  } catch (e) { if (e.message !== 'unauth') toast(e.message); if (btn) { btn.disabled = false; btn.innerHTML = icon('shield', 14) + ' 确认强制关闭该单全部分享'; } }
}
function openReleaseShare(lid) {
  const related = shareTraceCache.filter(x => x.listing_id === lid);
  const first = related[0]; if (!first) return;
  openModal('<button class="modal-close" onclick="closeModal()" aria-label="关闭">' + icon('x', 18) + '</button>' +
    '<h3>解除强制关闭？</h3><div class="ms">' + esc(first.listing_code || '') + ' · ' + esc(first.listing_title || '') + '</div>' +
    '<div class="trace-release-note"><b>解除后</b>该供需单允许用户重新分享；<b>原有已撤销链接不会自动恢复</b>，必须由用户主动重新启用或生成新链接，确保失效链接不会在管理员解除瞬间自动复活。</div>' +
    '<div class="modal-actions"><button class="btn" onclick="closeModal()">取消</button><button class="btn btn-lime" id="releaseShareSubmit" onclick="submitReleaseShare(' + Number(lid) + ')">确认解除强制关闭</button></div>');
}
async function submitReleaseShare(lid) {
  const btn = document.getElementById('releaseShareSubmit'); if (btn) { btn.disabled = true; btn.textContent = '正在解除…'; }
  try {
    const r = await api('/api/admin/shares/listing/' + lid + '/release', jsonBody('POST', {}));
    closeModal(); toast(r.message || '已解除强制关闭');
    await showShareTraces();
  } catch (e) { if (e.message !== 'unauth') toast(e.message); if (btn) { btn.disabled = false; btn.textContent = '确认解除强制关闭'; } }
}

function showAbout() {
  routeSeq++;
  renderShell('about', '<b>关于与开发者</b>', '');
  const modelCount = state.models.length || 10;
  $('#page').innerHTML = '<div class="page-head"><div><h1>关于 BidMart</h1><p>GPU Computing Server-BidMart · BidMart Community · v0.1.0-community · Web</p></div></div>' +
  '<div class="about-grid"><section class="panel"><div style="font-size:11.5px;letter-spacing:.16em;color:#64805b" class="model-name-cell">ABOUT BIDMART · V0.1.0 Community</div>' +
    '<h2 style="margin:10px 0 5px;font-size:34px;line-height:1.25;letter-spacing:-.8px">把复杂的算力供需，<br>做成清晰、可信的<span style="color:#749d1d">交易信息流</span>。</h2>' +
    '<div style="color:var(--muted);font-size:14.5px;line-height:1.85">GPU Computing Server-BidMart 是面向 GPU 服务器与加速卡交易团队的供需工作台：从微信原文的智能识别，到独立编号、多币种金额与居间费结构化、居间费承担方区分、自动匹配、附件下载、分享与 PDF。</div>' +
    '<div class="summary-chips"><div class="summary-chip"><div class="ck">GPU 型号库</div><div class="cv">' + modelCount + ' <small>个</small></div></div><div class="summary-chip"><div class="ck">币种</div><div class="cv">4 <small>种</small></div></div><div class="summary-chip"><div class="ck">终端</div><div class="cv">4 <small>端</small></div></div></div>' +
  '<div class="form-actions about-actions"><span class="btn btn-dark">Android 源码随仓库提供</span><button class="btn btn-lime" id="installBtn" onclick="installApp()" style="display:none">安装 PWA 到主屏幕</button></div>' +
  '<div class="input-tip">安卓源代码位于仓库 android/BidMartNative，请使用自己的 HTTPS 服务地址与签名进行构建。</div>' +
    '<div class="input-tip">功能：供需盘、智能录入、GPU 型号库、多币种 / 交易地、智能匹配、附件下载、分享 H5、PDF 导出、PWA / 安卓 App 入口。</div>' +
    '<div class="form-actions" style="margin-top:10px"><button class="btn btn-sm" onclick="openChangePassword()">' + icon('shield', 13) + ' 修改登录密码</button>' + (deletionCanAdmin() ? '<a class="btn btn-sm danger" href="#/deletions">' + icon('trash', 13) + ' 删除管理</a>' : '') + (deletionCanAdmin() ? '<a class="btn btn-sm" href="#/share-traces">' + icon('share', 13) + ' 分享追溯</a>' : '') + ((state.user || {}).role === 'superadmin' ? '<a class="btn btn-sm" href="#/accounts">' + icon('users-round', 13) + ' 账号与权限管理</a>' : '') + '</div></section>' +
    '<section class="dev-card"><div class="dev-main"><img class="dev-avatar" src="/static/byang-avatar.jpg" alt="开发者 Byang 的头像"><div><div class="dev-name">Byang</div><div class="dev-role">DEVELOPER · BIDMART</div><div style="font-size:12.5px;color:#8da2b7;margin-top:3px">开发者 · 产品设计与开发</div></div></div>' +
    '<div class="dev-quote">“让每一条 GPU 供需信息，都有编号、有依据、有下一步。”<br>BidMart 由 Byang 设计与开发。</div>' +
    '<div class="summary-chips"><div class="summary-chip" style="background:rgba(255,255,255,.05);border-color:rgba(255,255,255,.1)"><div class="ck" style="color:#8fa2b4">当前账号</div><div style="color:#fff;font-size:15px;font-weight:700;margin-top:4px">' + esc((state.user || {}).display_name || '') + ' · ' + esc((state.user || {}).username || '') + '</div></div></div>' +
    '<div class="form-actions"><button class="btn btn-sm" style="background:transparent;color:#d9e5f0;border-color:rgba(255,255,255,.18)" onclick="openChangePassword()">修改登录密码</button><button class="btn btn-sm" style="background:transparent;color:#d9e5f0;border-color:rgba(255,255,255,.18)" onclick="doLogout()">退出登录</button></div></section></div>' +
    '<div class="page-note">Developer Byang · 头像由开发者提供 · GPU Computing Server-BidMart</div>';
  const ib = document.getElementById('installBtn'); if (ib && installPrompt) ib.style.display = 'inline-flex';
}
async function installApp() {
  if (!installPrompt) { toast('浏览器未提供安装入口；可在浏览器菜单选择「添加到主屏幕」'); return; }
  installPrompt.prompt();
  try { await installPrompt.userChoice; } catch (e) {}
  installPrompt = null;
}

/* ------------------------------------------------------------------ */
/* Routing / boot                                                      */
/* ------------------------------------------------------------------ */
async function route() {
  if (!state.user) { showLogin(); return; }
  const raw = location.hash.slice(1) || '/listings';
  const i = raw.indexOf('?');
  const path = i >= 0 ? raw.slice(0, i) : raw;
  const params = new URLSearchParams(i >= 0 ? raw.slice(i + 1) : '');
  const seg = path.split('/').filter(Boolean);
  try {
    if (seg[0] === 'login') { history.replaceState(null, '', '#/listings'); await showListings(new URLSearchParams()); return; }
    if (seg[0] === 'listings' && !seg[1]) return await showListings(params);
    if (seg[0] === 'listing' && seg[1]) return await showDetail(Number(seg[1]));
    if (seg[0] === 'intake') return await showIntake(params);
    if (seg[0] === 'matches') return await showMatches();
    if (seg[0] === 'models') return await showModels();
if (seg[0] === 'files') return await showFiles();
if (seg[0] === 'about') return showAbout();
if (seg[0] === 'deletions') return await showDeletions();
if (seg[0] === 'share-traces') return await showShareTraces();
if (seg[0] === 'accounts') return await showAccounts();
    history.replaceState(null, '', '#/listings');
    await showListings(new URLSearchParams());
  } catch (e) {
    if (e.message !== 'unauth') {
      console.error(e);
      renderShell('', 'BidMart', '<div class="empty-state"><b>页面加载失败</b>' + esc(e.message || e) + '</div>');
    }
  }
}

window.addEventListener('beforeinstallprompt', e => { e.preventDefault(); installPrompt = e; const b = document.getElementById('installBtn'); if (b) b.style.display = 'inline-flex'; });

/* Mobile keyboard viewport guard. The IME shrinks the visual viewport on an
   Android/iOS browser. Detect that real shrink (not just a programmatic focus),
   hide non-essential chrome, and bring the focused field into the middle of the
   remaining viewport so no input is ever left behind the keyboard. */
let typingViewportBefore = 0;
let revealFieldTimer = 0;
function isTypingTarget(el) {
  return !!(el && el.matches && el.matches('input:not([type="button"]):not([type="checkbox"]):not([type="radio"]):not([type="file"]):not([type="range"]), textarea, [contenteditable="true"]'));
}
function syncAppViewportHeight() {
  const h = window.visualViewport ? window.visualViewport.height : window.innerHeight;
  document.documentElement.style.setProperty('--app-vh', Math.round(h) + 'px');
}
function revealTypingField(el) {
  if (!el || !el.isConnected) return;
  const r = el.getBoundingClientRect();
  const vv = window.visualViewport;
  const top = vv ? vv.offsetTop : 0;
  const height = vv ? vv.height : window.innerHeight;
  if (r.top - top < 12 || r.bottom - top > height - 16) {
    el.scrollIntoView({ block: 'center', inline: 'nearest', behavior: 'smooth' });
  }
}
function scheduleTypingFieldReveal(el) {
  clearTimeout(revealFieldTimer);
  revealFieldTimer = setTimeout(() => {
    if (isTypingTarget(document.activeElement) && document.documentElement.classList.contains('kb-focus')) {
      revealTypingField(document.activeElement);
    }
  }, 320);
}
function onTypingViewportChange() {
  syncAppViewportHeight();
  const el = document.activeElement;
  if (!isTypingTarget(el)) {
    document.documentElement.classList.remove('kb-focus');
    return;
  }
  const height = window.visualViewport ? window.visualViewport.height : window.innerHeight;
  if (!document.documentElement.classList.contains('kb-focus')) {
    if (typingViewportBefore > 0 && height < typingViewportBefore - 110) {
      document.documentElement.classList.add('kb-focus');
    }
  } else if (typingViewportBefore > 0 && height >= typingViewportBefore - 60) {
    document.documentElement.classList.remove('kb-focus');
  }
  scheduleTypingFieldReveal(el);
}
window.addEventListener('focusin', e => {
  if (!isTypingTarget(e.target)) return;
  if (!document.documentElement.classList.contains('kb-focus')) {
    typingViewportBefore = window.visualViewport ? window.visualViewport.height : window.innerHeight;
  }
  scheduleTypingFieldReveal(e.target);
});
window.addEventListener('focusout', () => {
  setTimeout(() => {
    if (!isTypingTarget(document.activeElement)) {
      document.documentElement.classList.remove('kb-focus');
      typingViewportBefore = 0;
    }
  }, 90);
});
window.addEventListener('resize', onTypingViewportChange);
window.addEventListener('orientationchange', () => { document.documentElement.classList.remove('kb-focus'); typingViewportBefore = 0; });
window.addEventListener('hashchange', () => { document.documentElement.classList.remove('kb-focus'); typingViewportBefore = 0; });
if (window.visualViewport) window.visualViewport.addEventListener('resize', onTypingViewportChange);
syncAppViewportHeight();

async function boot() {
  try {
    const r = await fetch('/api/auth/me').then(x => x.json());
    state.user = r.user || null;
  } catch (e) { state.user = null; }
  if (state.user) {
    await loadModels();
    if (!location.hash || location.hash === '#/login') history.replaceState(null, '', '#/listings');
    await route();
  } else {
    showLogin();
  }
  if ('serviceWorker' in navigator) {
    try { navigator.serviceWorker.register('/sw.js').catch(() => {}); } catch (e) {}
  }
}

boot();
