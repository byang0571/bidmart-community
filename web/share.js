'use strict';
(function () {
  const root = document.getElementById('shareRoot');
  const token = location.pathname.split('/').filter(Boolean).pop() || '';
  function esc(v) { return String(v == null ? '' : v).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]); }
  function chunks(n) {
    n = Number(n || 0); const a = Math.abs(n);
    if (a >= 1e8) return [String(Math.round(n / 1e8 * 100) / 100), '亿'];
    if (a >= 1e4) return [(n / 1e4).toLocaleString('en-US', { maximumFractionDigits: 2 }), '万'];
    return [n.toLocaleString('en-US'), ''];
  }
  function moneyText(parts) { return (parts || []).map(c => (c.currency || '') + ' ' + chunks(c.amount).join('')).join(' + ') || '—'; }
  function amountHTML(parts) {
    if (!parts || !parts.length) return '<span class="money-empty">待确认</span>';
    return parts.map((c, i) => (i ? '<span class="plus">+</span>' : '') + '<span class="money-part"><span class="cur' + (c.currency === 'USDT' ? ' usdt' : '') + '">' + esc(c.currency) + '</span>' + esc(chunks(c.amount)[0]) + (chunks(c.amount)[1] ? '<span class="unit">' + chunks(c.amount)[1] + '</span>' : '') + '</span>').join('');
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
  function publicQuoteLines(lines, p) {
    const out = [], index = {};
    (lines || []).forEach(line => {
      const kind = line.kind || '';
      let key = null, label = line.label || '', subtitle = line.subtitle || '';
      if (kind === 'extra') {
        key = 'extra_' + (line.side || '');
        label = '本次居间服务合同';
        subtitle = '本次报价对应的居间合同';
      } else if (kind === 'seller_cap') {
        key = 'seller_cap';
        label = '本次居间服务合同';
        subtitle = '按报价约定由卖方承担';
      } else if (kind === 'buyer_excess') {
        if (p && p.all_buyer_rebate) {
          key = 'buyer_all';
          label = '本次居间服务合同';
          subtitle = '本次额外居间由买方承担';
        } else {
          key = 'buyer_excess';
          label = '超出返点上限 · 买家返';
          subtitle = line.subtitle || '卖价可返上限；超出部分由买方承担';
        }
      }
      if (!key) { out.push({ ...line, money: line.money || [] }); return; }
      if (!(key in index)) {
        index[key] = out.length;
        out.push({ ...line, label, subtitle, money: [] });
      }
      out[index[key]].money = out[index[key]].money.concat(line.money || []);
    });
    return out.map(x => ({ ...x, money: sumMoneyParts([x.money || []]) }));
  }
  function qty(l) {
    let mn = l.quantity_min, mx = l.quantity_max, q = l.quantity; if (mn == null && mx == null) mn = mx = q;
    if (mn == null && mx == null) return '数量待确认';
    const unit = l.quantity_unit || '台';
    const isMoq = l.quantity_max == null && l.quantity == null && l.quantity_min != null;
    const base = isMoq ? (String(Number(mn)) + ' ' + unit + '起订') : ((mn == mx ? String(Number(mn)) : String(Number(mn)) + '–' + String(Number(mx))) + ' ' + unit);
    if (l.direction === 'buy') {
      return base + (l.can_split ? (l.split_min ? ' · 同意握手单 ' + l.split_min + ' ' + unit : ' · 同意握手单（数量待补充）') : ' · 不同意握手单');
    }
    return base + (l.can_split && l.split_min ? ' · 可拆 ' + l.split_min + ' ' + unit : '');
  }
  function capOf(l) {
    const a = l && Array.isArray(l.rebate_cap_money) ? l.rebate_cap_money : [];
    const x = a.find(c => Number(c && c.amount || 0) > 0);
    return x ? { currency: String(x.currency || '').toUpperCase(), amount: Number(x.amount) } : null;
  }
  function loc(l) {
    if (l.trade_location) return l.trade_location;
    if (l.trade_location_type === 'domestic') return '国内' + (l.trade_location_city ? ' · ' + l.trade_location_city : '');
    if (l.trade_location_type === 'overseas') return '海外' + (l.trade_location_region ? ' · ' + l.trade_location_region : '');
    return '未提及';
  }
  function cxLabel(v) { return v === 'CX7' ? 'CX7' : v === 'CX8' ? 'CX8' : v === 'N/A' ? '不适用' : '待确认'; }
  function supplyInfo(l) {
    if (!l || l.direction !== 'sell') return null;
    const futures = l.supply_type === 'futures';
    return { type: futures ? 'futures' : 'spot', label: futures ? '期货' : '现货', cycle: futures ? String(l.supply_cycle || '').trim() : '' };
  }
  function supplyBadgeHTML(l, includeCycle = true) {
    const s = supplyInfo(l);
    if (!s) return '';
    return '<span class="supply-chip ' + s.type + '"><i class="supply-dot"></i><span class="supply-kind">' + s.label + '</span>' + (includeCycle && s.cycle ? '<span class="supply-cycle">' + esc(s.cycle) + '</span>' : '') + '</span>';
  }
  function tradeDateParts(iso) {
    const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(iso || ''); if (!m) return null;
    const y = Number(m[1]), mo = Number(m[2]), d = Number(m[3]); const dt = new Date(iso + 'T00:00:00');
    if (isNaN(dt) || dt.getFullYear() !== y || dt.getMonth() !== mo - 1 || dt.getDate() !== d) return null;
    return { year: m[1], month: mo, day: d, md: mo + '月' + d + '日', weekday: ['周日', '周一', '周二', '周三', '周四', '周五', '周六'][dt.getDay()] };
  }
  function scheduleHTML(l) {
    const dates = Array.isArray(l.trade_dates) ? l.trade_dates.filter(x => tradeDateParts(x)) : [];
    const note = (l.trade_time || '').trim();
    if (!dates.length && !note) return '';
    if (dates.length) {
      const tiles = dates.map(iso => { const p = tradeDateParts(iso); return '<div class="schedule-date" data-date="' + esc(iso) + '"><span class="sd-year">' + esc(p.year) + '</span><b>' + esc(p.md) + '</b><span class="sd-weekday">' + esc(p.weekday) + '</span></div>'; }).join('');
      return '<div class="schedule-block"><div class="schedule-head"><span class="schedule-title">到货 / 可交易日期</span>' + (dates.length > 1 ? '<span class="schedule-count">共 ' + dates.length + ' 个日期</span>' : '') + '</div><div class="schedule-dates">' + tiles + '</div>' + (note ? '<div class="schedule-note">其他时间说明：' + esc(note) + '</div>' : '') + '</div>';
    }
    return '<div class="schedule-block"><div class="schedule-head"><span class="schedule-title">可交易时间</span></div><div class="schedule-note-text">' + esc(note) + '</div></div>';
  }
  function saleNotesHTML(l) {
    const notes = l.direction === 'sell' && Array.isArray(l.sale_notes) ? l.sale_notes.map(x => String(x == null ? '' : x).trim()).filter(Boolean) : [];
    if (!notes.length) return '';
    return '<section class="sale-notes" id="saleNotes"><div class="sale-notes-head"><span class="sale-notes-badge">卖方特别备注</span><span class="sale-notes-en">SELLER NOTES</span><span class="sale-notes-count">' + notes.length + ' 条</span></div><div class="sale-notes-list">' + notes.map(n => '<div class="sale-note"><i></i><span>' + esc(n) + '</span></div>').join('') + '</div></section>';
  }
  function flow(l) { return (l.flow_steps || []).map(s => s && s.title ? s.title : s).filter(Boolean).join(' → ') || '未填写'; }
  function configHTML(l) {
    const cfg = l.config_sheet;
    if (!cfg || typeof cfg !== 'object' || !Array.isArray(cfg.items) || !cfg.items.length) return '';
    const chips = (cfg.highlights || []).filter(Boolean).map(x => '<span class="config-chip">' + esc(x) + '</span>').join('');
    const rows = cfg.items.map((x, i) => '<tr>' +
      '<td data-label="项 / 类别"><span class="config-seq">' + String(i + 1).padStart(2, '0') + '</span> ' + esc(x.category || '配置') + '</td>' +
      '<td data-label="SMC 料号"><span class="config-part">' + esc(x.part_no || '') + '</span></td>' +
      '<td data-label="物料描述">' + esc(x.description || '') + '</td>' +
      '<td data-label="数量" class="config-qty">×' + esc(x.qty == null ? '' : x.qty) + '</td>' +
    '</tr>').join('');
    const notes = (cfg.notes || []).filter(Boolean).map(x => '<div>' + esc(x) + '</div>').join('');
    return '<section class="panel config-sheet-panel"><h2 class="panel-title">服务器配置单 <span class="meta">' + esc(cfg.scope || '单台 BOM') + ' · ' + cfg.items.length + ' 项</span></h2>' +
      '<div class="config-sheet-head"><div class="config-sheet-title">' + esc(cfg.title || '服务器配置单') + '</div>' +
      (cfg.subtitle ? '<div class="config-sheet-sub">' + esc(cfg.subtitle) + '</div>' : '') +
      (chips ? '<div class="config-sheet-chips">' + chips + '</div>' : '') + '</div>' +
      '<div class="table-wrap config-table-wrap"><table class="data-table config-table"><thead><tr><th>项 / 类别</th><th>SMC Product ID</th><th>SMC Material Description</th><th class="config-qty">Qty</th></tr></thead><tbody>' + rows + '</tbody></table></div>' +
      (notes ? '<div class="config-sheet-notes">' + notes + '</div>' : '') +
      '<div class="config-sheet-source">配置来源：' + esc(cfg.source || '附件截图识别') + '</div></section>';
  }
  function showError(msg) { root.innerHTML = '<div class="share-error"><b>无法打开分享</b>' + esc(msg || '分享链接无效或已过期') + '</div>'; }
  function badge(txt, cls) { return '<span class="badge ' + cls + '">' + esc(txt) + '</span>'; }
  function pricingHTML(l, s) {
    const p = s && s.pricing;
    if (!p || !p.price_mode) return '';
    const absorbed = !!p.main_absorbed;
    const side = absorbed ? '' : (p.rebate_side || l.rebate_side || 'pending');
    const sideLabel = absorbed ? '' : (side === 'buy' ? '买返' : side === 'sell' ? '卖返' : '待确认');
    const payer = absorbed ? '' : (p.rebate_payer || (side === 'buy' ? '买方承担' : side === 'sell' ? '卖方承担' : '待确认'));
    const lines = (p.show_commission !== false && Array.isArray(p.lines)) ? publicQuoteLines(p.lines, p) : [];
    const main = p.main_money || l.main_money || [];
    const isCapped = p.price_mode === 'sell_capped';
    const cap = isCapped ? (Array.isArray(p.rebate_cap_money) && p.rebate_cap_money[0]) : null;
    const unit = p.quantity_unit || l.quantity_unit || p.rebate_cap_unit || '套';
    const unitBasis = (p.price_basis || l.price_basis) === 'unit' || p.extra_basis === 'unit' || !!p.rebate_cap_unit;
    const unitSuffix = unitBasis ? ' / ' + unit : '';
    const total = (Array.isArray(p.total_money) && p.total_money.length) ? p.total_money : sumMoneyParts([main, ...lines.map(x => x.money || [])]);
    const capUnit = unit;
    const capText = cap ? moneyText([cap]) + '/' + capUnit : '';
    // 对外 H5 不展示任何“已含额外居间/已含返点”的合并提示；合并明细只在内部报价端显示。
    const mainTitle = '主合同金额';
    const mainSub = '按主合同金额列示';
    const parts = [];
    if (main.length) parts.push({ label: mainTitle, sub: mainSub, money: main, kind: 'main' });
    lines.forEach(line => parts.push({ label: line.label || '居间/返点', sub: line.subtitle || '', money: line.money || [], side: line.side || '', kind: line.kind || '' }));
    const summaryParts = parts.map(x => esc(x.label) + ' ' + esc(moneyText(x.money)) + unitSuffix).join(' + ');
    const totalSub = total.length > 1
      ? '多币种分别合计，不做汇率折算'
      : '本报价全部对外可见金额合计' + (parts.length > 1 ? '（主合同 + 居间/返点）' : '');
    let html = '<section class="panel share-pricing"><div class="share-price-head"><h2 class="panel-title">对外报价与金额构成</h2>' +
      (absorbed ? '' : '<span class="share-price-side">' + esc(isCapped ? (p.all_buyer_rebate ? '卖价可返 · 全部买家返' : '卖价可返') : sideLabel) + ' · ' + esc(payer) + '</span>') + '</div>' +
      '<div class="sp-total-hero"><div class="sp-total-label">对外总金额' + (unitBasis ? '（每' + esc(unit) + '）' : '') + '</div>' +
      '<div class="sp-total-money">' + amountHTML(total) + (unitSuffix ? '<span class="sp-total-unit">' + esc(unitSuffix) + '</span>' : '') + '</div>' +
      '<div class="sp-total-sub">' + summaryParts + '</div></div>' +
      '<div class="sp-breakdown"><div class="sp-breakdown-head"><span>金额构成</span><span>' + (total.length > 1 ? '多币种分别合计 · 不折算' : '逐项列明') + '</span></div>';
    parts.forEach((x, i) => {
      html += '<div class="sp-breakdown-row ' + esc(x.kind) + '"><div class="sp-bd-label"><b>' + esc(x.label) + '</b>' + (x.sub ? '<small>' + esc(x.sub) + '</small>' : '') + (x.side ? '<small>承担方：' + esc(x.side) + '</small>' : '') + '</div><div class="sp-bd-money">' + amountHTML(x.money) + (unitSuffix ? '<span class="sp-unit">' + esc(unitSuffix) + '</span>' : '') + '</div></div>';
    });
    html += '<div class="sp-breakdown-row total"><div class="sp-bd-label"><b>对外总金额</b><small>' + esc(totalSub) + '</small></div><div class="sp-bd-money">' + amountHTML(total) + (unitSuffix ? '<span class="sp-unit">' + esc(unitSuffix) + '</span>' : '') + '</div></div></div>';
    if (isCapped && cap) {
      const extra = sumMoneyParts([p.extra_commission_money || []]);
      html += '<div class="sp-expression">卖价可返上限：' + esc(capText) + (extra.length ? ' · 本次额外居间：' + esc(moneyText(extra) + '/' + capUnit) : ' · 本次未填额外居间') + '</div>';
      if (p.all_buyer_rebate) html += '<div class="sp-expression">全部额外居间由买家承担：' + esc(moneyText(p.buyer_excess_money) + '/' + capUnit) + '</div>';
      else if (p.buyer_excess_money && p.buyer_excess_money.length) html += '<div class="sp-expression">超出上限转买家返：' + esc(moneyText(p.buyer_excess_money) + '/' + capUnit) + '</div>';
    }
    if (p.show_commission === false) html += '<div class="sp-hidden">本报价未公开居间合同金额。</div>';
    return html + '</section>';
  }
  function chain() {
    fetch('/api/share/' + encodeURIComponent(token)).then(r => r.json().then(d => ({ ok: r.ok, status: r.status, d }))).then(x => {
      if (!x.ok) return showError(x.d && x.d.error);
      render(x.d);
    }).catch(e => showError('网络错误：' + e.message));
  }
  function render(data) {
    const l = data.listing, s = data.share, h = l._hidden || {}, atts = l.attachments || [];
    document.title = (l.title || '供需信息') + ' · ' + l.code + ' · BidMart';
    const dirCls = l.direction === 'sell' ? 'b-sell' : 'b-buy';
    const hidden = [];
    if (h.commission_amount && l.direction === 'sell') hidden.push('原单居间合同金额');
    const absorbed = !!(s.pricing && s.pricing.main_absorbed);
    const rb = absorbed ? '' : (l.rebate_side === 'buy' ? '买返' : l.rebate_side === 'sell' ? '卖返' : '待确认');
    const rbPayer = absorbed ? '' : (l.rebate_side === 'buy' ? '买方承担' : l.rebate_side === 'sell' ? '卖方承担' : '待确认');
    const attHTML = atts.length ? atts.map(a => {
      const ext = (a.filename.split('.').pop() || '').toUpperCase();
      const can = a.can_download && a.download_url;
      return '<div class="share-attach"><div class="ico">' + esc(ext.slice(0, 4)) + '</div><div class="fmain"><div class="fn">' + esc(a.filename) + '</div>' + (a.description ? '<div class="fdesc"><span>说明</span>' + esc(a.description) + '</div>' : '') + '<div class="fs">' + (a.kind === 'image' ? '图片' : a.kind === 'video' ? '视频' : '文档') + ' · ' + Math.max(1, Math.round(a.size / 1024)) + ' KB</div></div>' +
        (can ? '<div class="act"><button type="button" class="btn btn-sm" onclick="openSharePreview(' + Number(a.id) + ')">预览</button><a class="btn btn-sm btn-dark" href="' + esc(a.download_url) + '">下载 ↓</a></div>' : '<div style="margin-left:auto;font-size:9px;color:var(--subtle)">分享人未开启附件预览/下载</div>') + '</div>';
    }).join('') : '<div class="share-noatt">发布者没有上传附件</div>';
    const supply = supplyInfo(l);
    const meta = [
      ...(supply ? [['供货类型', supply.label]] : []),
      ['交易地', loc(l)],
      ['结算币种', Array.from(new Set((l.main_money || []).map(c => c.currency))).join(' / ') || '未提及'],
      ['报价口径', l.price_basis === 'total' ? '总价' : l.price_basis === 'unit' ? (l.quantity_unit === '套' || l.product_form === '模组' ? '单套价' : '单台价') : '待确认'],
      ['品牌', l.brand || '未提及'], ['GPU 型号', l.gpu_model || '未确认'],
      ['规格', l.spec || '未提及'],
      ...(l.product_form === '模组' ? [] : [['CX 硬件', cxLabel(l.cx_version)]]),
      ...(capOf(l) ? [['卖价可返上限（每' + (l.quantity_unit || '套') + '）', moneyText([capOf(l)])]] : []),
      ['上限价', (l.cap_money || []).length ? moneyText(l.cap_money) : '未提及'],
      ['发票 / 税务要求', l.invoice_mode || '未填写'],
      ...(l.product_form ? [['商品形态', l.product_form]] : []),
      ...((l.goods_tags || []).length ? [['货物属性 / 通道', (l.goods_tags || []).join(' / ')]] : []),
    ].map(x => '<div><div class="k">' + esc(x[0]) + '</div><div class="v' + (x[1].includes('未') || x[1] === '待确认' ? ' pending' : '') + '">' + esc(x[1]) + '</div></div>').join('');
    const chainHTML = (l.flow_steps || []).length ? '<div class="flowsteps">' + l.flow_steps.map((s0, i) => '<div class="flowstep"><div class="dot">' + (i + 1) + '</div><div class="name">' + esc(s0.title || s0) + '</div></div>').join('') + '</div>' : '未填写';
    const reqHTML = (l.requirements || []).length ? '<div class="reqrow">' + l.requirements.map(x => '<span class="req">' + esc(x) + '</span>').join('') + '</div>' : '<div style="font-size:10px;color:var(--subtle)">未填写交易强制条件</div>';
    const cxChip = l.cx_version ? badge(cxLabel(l.cx_version) + ' 硬件', 'b-ok') : '';
    const headTags = (supply ? supplyBadgeHTML(l, false) : '')
      + badge(loc(l), 'b-blue')
      + (l.goods_tags || []).map(t => badge(t, 'b-ok')).join('')
      + ((l.main_money || []).length > 1 ? badge('组合付款', 'b-warn') : '')
      + (absorbed ? '' : badge(rb, l.rebate_side === 'buy' ? 'b-buyback' : l.rebate_side === 'sell' ? 'b-sellback' : 'b-neutral'))
      + cxChip;
    const supplyCycleHTML = supply && supply.type === 'futures' && supply.cycle ? '<div class="share-supply-cycle"><span>期货供货周期</span><b>' + esc(supply.cycle) + '</b></div>' : '';
    const wmText = s.watermark_text || ('分享人：' + (s.sharer_name || '分享人') + ' · 追溯码：' + (s.trace_code || ''));
    const wmTiles = Array.from({ length: 36 }, () => '<span>' + esc(wmText) + '</span>').join('');
    const pricing = pricingHTML(l, s);
    const legacyComm = l.direction === 'sell' ? (l.commission_money || []).filter(x => Number(x && x.amount || 0) !== 0) : [];
    const legacyTotal = sumMoneyParts([l.main_money || [], legacyComm]);
    const legacyUnit = l.quantity_unit || '台';
    const legacyTotalLabel = l.direction === 'buy' ? '目标采购价' : ('对外总金额' + (l.price_basis === 'unit' ? '（每' + legacyUnit + '）' : ''));
    const legacyBreakdown = l.direction === 'sell'
      ? ('主合同 ' + moneyText(l.main_money) + (legacyComm.length ? ' + 原单居间 ' + moneyText(legacyComm) : ''))
      : '原币金额';
    const commissionLegacy = l.direction === 'buy' ? '' : ((l.commission_money || []).length ? '<div class="deal-cell"><div class="deal-label">原单居间合同金额</div><div class="deal-money">' + amountHTML(l.commission_money) + '</div><div class="deal-sub">已按分享设置公开</div></div>' : '<div class="deal-cell empty"><div class="deal-label">原单居间合同金额</div><div class="deal-money">已隐藏</div><div class="deal-sub">发布者未公开</div></div>');
    const legacyAmounts = '<div class="deal-band share-amounts">' +
      '<div class="deal-cell"><div class="deal-label">' + esc(legacyTotalLabel) + ((l.main_money || []).length > 1 ? ' <em>组合付款</em>' : '') + '</div><div class="deal-money">' + amountHTML(legacyTotal.length ? legacyTotal : l.main_money) + '</div><div class="deal-sub">' + esc(legacyBreakdown) + '</div></div>' +
      commissionLegacy +
      '<div class="deal-cell rebate' + (l.rebate_side === 'pending' ? ' empty' : '') + '"><div class="deal-label">' + (l.direction === 'buy' ? '返点偏好' : '居间费承担方') + '</div><div class="deal-money">' + esc(rbPayer) + '</div><div class="deal-sub">' + (l.rebate_side === 'buy' ? '买返 · 居间费由买方出' : l.rebate_side === 'sell' ? '卖返 · 居间费由卖方出' : l.rebate_side === 'none' ? '无居间费' : '待确认') + '</div></div></div>';
    root.innerHTML = '<article class="share-card">' +
      '<div class="share-wm-banner"><b>责任水印</b><span>本页由 ' + esc(s.sharer_name || '分享人') + ' 分享 · 追溯码 ' + esc(s.trace_code || '') + '</span><em>谁分享谁负责 · 水印固定不可关闭</em></div>' +
      '<header class="share-hero">' +
        '<div class="share-kicker">' +
          '<div class="share-kicker-main"><span class="share-type ' + dirCls + '">' + (l.direction === 'sell' ? '出售' : '采购') + '</span><span class="share-code">' + esc(l.code) + '</span><span class="share-status"><i></i>' + esc(l.status === 'active' ? '有效' : (l.status || '有效')) + '</span></div>' +
          '<div class="share-tools"><a class="btn btn-sm btn-dark" href="/api/share/' + encodeURIComponent(token) + '/pdf">↓ 下载 PDF</a><button class="btn btn-sm" onclick="copyLink()">复制链接</button></div>' +
        '</div>' +
        '<div class="share-title-line"><h1>' + esc(l.title || '') + '</h1><span class="share-qty">' + esc(qty(l)) + '</span></div>' +
        '<div class="share-sub">对外脱敏分享 · 更新于 ' + esc((l.updated_at || '').slice(0, 16)) + '</div>' +
        '<div class="share-tags">' + headTags + '</div>' + supplyCycleHTML +
      '</header>' +
      (pricing || legacyAmounts) +
      saleNotesHTML(l) +
      (hidden.length ? '<div class="hidden-note">该分享为对外脱敏版，已隐藏：' + esc(hidden.join('、')) + (h.raw_text ? '、原始消息' : '') + '</div>' : '') +
      configHTML(l) +
      '<div class="share-grid"><section class="panel"><h2 class="panel-title">设备与交易条件</h2>' + scheduleHTML(l) + '<div class="share-meta">' + meta + '</div><div data-requirements style="margin-top:10px"><div style="font-size:10px;color:var(--muted);margin-bottom:5px">交易强制条件</div>' + reqHTML + '</div></section>' +
      '<section class="panel"><h2 class="panel-title">交易流程</h2>' + chainHTML + '</section>' +
      '<section class="panel"><h2 class="panel-title">附件与合同 <span class="meta">' + atts.length + ' 个 · ' + (s.allow_download ? '预览/下载已开启' : '预览/下载未开启') + '</span></h2>' + attHTML + '</section></div>' +
      '<div class="share-foot"><span>GPU Computing Server-BidMart · BidMart Community · 对外分享页</span><span>Developer · Byang</span></div>' +
      '<div class="share-watermark" id="shareWatermark" aria-hidden="true">' + wmTiles + '</div></article>';
  }
  function shareTableHTML(rows) {
    return '<div class="preview-table-wrap"><table class="data-table preview-table"><tbody>' + (rows || []).map(row => '<tr>' + (row || []).map(cell => '<td>' + esc(cell == null ? '' : cell) + '</td>').join('') + '</tr>').join('') + '</tbody></table></div>';
  }
  function shareBlocksHTML(blocks) {
    return (blocks || []).map(b => b.type === 'table' ? shareTableHTML(b.rows) : b.type === 'heading' ? '<h4 class="preview-doc-heading">' + esc(b.text) + '</h4>' : '<p class="preview-doc-p">' + esc(b.text).replace(/\n/g, '<br>') + '</p>').join('') || '<div class="preview-empty">文档中没有可提取的文字内容。</div>';
  }
  function sharePreviewHTML(p) {
    if (!p) return '<div class="preview-empty">暂无预览内容</div>';
    if (p.type === 'unsupported') return '<div class="preview-unsupported"><b>此文件暂不支持在线渲染</b><p>' + esc(p.message || '请下载原件查看。') + '</p></div>';
    if (p.type === 'image') return '<div class="preview-media"><img src="' + esc(p.url) + '" alt="图片预览"></div>';
    if (p.type === 'pdf') return '<iframe class="preview-frame" src="' + esc(p.url) + '#view=FitH&toolbar=1" title="PDF 在线预览"></iframe>';
    if (p.type === 'video') return '<div class="preview-media"><video controls preload="metadata" src="' + esc(p.url) + '"></video></div>';
    if (p.type === 'text') return '<pre class="preview-text">' + esc(p.content || '') + '</pre>';
    if (p.type === 'table' || p.type === 'spreadsheet') return '<div class="preview-tables">' + (p.sheets || []).map((s, i) => '<div class="preview-sheet"><div class="preview-sheet-title">' + esc(s.name || ('工作表 ' + (i + 1))) + '</div>' + shareTableHTML(s.rows) + '</div>').join('') + '</div>';
    if (p.type === 'document') return '<div class="preview-doc">' + shareBlocksHTML(p.blocks) + '</div>';
    if (p.type === 'slides') return '<div class="preview-slides">' + (p.slides || []).map(s => '<section class="preview-slide"><div class="preview-sheet-title">' + esc(s.name || '') + '</div>' + shareBlocksHTML(s.blocks) + '</section>').join('') + '</div>';
    return '<div class="preview-empty">暂无可渲染内容</div>';
  }
  window.closeSharePreview = function () { const el = document.getElementById('sharePreviewModal'); if (el) el.remove(); };
  window.openSharePreview = async function (aid) {
    window.closeSharePreview();
    document.body.insertAdjacentHTML('beforeend', '<div class="modal-backdrop" id="sharePreviewModal" onclick="if(event.target===this)closeSharePreview()"><div class="modal preview-modal" role="dialog" aria-modal="true"><button class="modal-close" onclick="closeSharePreview()" aria-label="关闭">×</button><h3 id="sharePreviewTitle">文件在线预览</h3><div class="ms">分享页附件在线预览 · 不离开当前页面</div><div class="att-preview-body" id="sharePreviewBody"><div class="preview-loading">正在准备在线预览…</div></div><div class="modal-actions att-preview-actions" id="sharePreviewActions"><button class="btn" onclick="closeSharePreview()">关闭</button></div></div></div>');
    try {
      const r = await fetch('/api/share/' + encodeURIComponent(token) + '/attachments/' + Number(aid) + '/preview');
      const d = await r.json();
      if (!r.ok) throw new Error((d && d.error) || '预览失败');
      const p = d.preview || {}, meta = d.attachment || {};
      document.getElementById('sharePreviewTitle').textContent = p.filename || meta.filename || '文件在线预览';
      document.getElementById('sharePreviewBody').innerHTML = sharePreviewHTML(p);
      const acts = document.getElementById('sharePreviewActions'); let extra = '';
      if (['image', 'pdf', 'video'].includes(p.type) && p.url) extra += '<a class="btn btn-sm" href="' + esc(p.url) + '" target="_blank" rel="noopener">新窗口打开</a>';
      if (p.download_url || meta.download_url) extra += '<a class="btn btn-sm btn-dark" href="' + esc(p.download_url || meta.download_url) + '">下载原件</a>';
      acts.innerHTML = '<div class="preview-actions-left">' + extra + '</div><button class="btn" onclick="closeSharePreview()">关闭</button>';
    } catch (e) {
      document.getElementById('sharePreviewBody').innerHTML = '<div class="preview-unsupported"><b>无法预览</b><p>' + esc(e.message || '请稍后重试') + '</p></div>';
    }
  };
  window.copyLink = function () {
    const t = location.href;
    if (navigator.clipboard && window.isSecureContext) navigator.clipboard.writeText(t).then(() => alert('链接已复制'), () => prompt('请复制链接', t));
    else prompt('请复制链接', t);
  };
  chain();
})();
