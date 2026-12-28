package com.codegraph.analysis;

import com.codegraph.util.Json;

import java.util.List;
import java.util.Map;

/**
 * v0.7.0（M-5）：把依赖图渲染为单文件交互式 HTML（无外部依赖、无网络请求，浏览器直接打开）。
 *
 * <p>图数据来自 {@link AnalysisService#dependencyGraph(int)}；页面内嵌 JSON，前端用 SVG + 简易力导向布局，
 * 支持缩放/平移、搜索高亮、按边类型过滤、点击节点查看详情与邻居。
 */
public final class DependencyGraphHtml {

    private DependencyGraphHtml() {
    }

    public static String render(Map<String, Object> graph, Map<String, Object> overview,
                                List<Object> checks, boolean ok, String generatedAt) {
        Map<String, Object> payload = Json.obj(
                "graph", graph,
                "overview", overview == null ? Map.of() : overview,
                "checks", checks == null ? List.of() : checks,
                "ok", ok,
                "generatedAt", generatedAt == null ? "" : generatedAt);
        String json = Json.compact(payload).replace("<", "\\u003c");
        return TEMPLATE.replace("/*__DATA__*/null", json);
    }

    private static final String TEMPLATE = """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>CodeGraph 依赖图</title>
<style>
:root{
  --bg:#0a1020; --panel:#0e1729; --panel2:#111d33; --border:#1e2d4a; --border-strong:#2b4066;
  --text:#dbe6f7; --muted:#8296b8; --accent:#57e0d6; --warn:#ffcd7e; --bad:#ff7a8a; --ok:#7ee787;
  --mono:ui-monospace,SFMono-Regular,Consolas,"Cascadia Mono","Courier New",monospace;
  --sans:-apple-system,BlinkMacSystemFont,"Segoe UI","Microsoft YaHei",sans-serif;
}
*{box-sizing:border-box}
html,body{margin:0;height:100%;background:var(--bg);color:var(--text);font-family:var(--sans);font-size:14px}
body{display:flex;flex-direction:column;overflow:hidden}
header{display:flex;align-items:center;gap:14px;flex-wrap:wrap;padding:12px 18px;border-bottom:1px solid var(--border);background:linear-gradient(180deg,#0d1729,#0a1020)}
header h1{margin:0;font-size:16px;letter-spacing:.02em}
header h1 span{color:var(--accent);font-family:var(--mono);font-size:12px;margin-left:6px}
.chips{display:flex;gap:8px;flex-wrap:wrap}
.chip{font-family:var(--mono);font-size:11px;color:var(--muted);background:var(--panel2);border:1px solid var(--border);border-radius:999px;padding:3px 10px}
.chip b{color:var(--text);font-weight:600}
.badge{font-family:var(--mono);font-size:11px;border-radius:999px;padding:3px 10px;border:1px solid var(--border-strong)}
.badge.ok{color:var(--ok);border-color:rgba(126,231,135,.4);background:rgba(126,231,135,.08)}
.badge.bad{color:var(--bad);border-color:rgba(255,122,138,.4);background:rgba(255,122,138,.08)}
main{flex:1;display:flex;min-height:0}
.toolbar{display:flex;align-items:center;gap:10px;flex-wrap:wrap;padding:8px 18px;border-bottom:1px solid var(--border);background:var(--panel)}
.toolbar input[type=search]{background:#0a1424;border:1px solid var(--border);color:var(--text);border-radius:8px;padding:6px 10px;font-family:var(--mono);font-size:12px;width:230px;outline:none}
.toolbar input[type=search]:focus{border-color:var(--accent)}
.toolbar button{background:var(--panel2);border:1px solid var(--border);color:var(--text);border-radius:8px;padding:6px 12px;font-size:12px;cursor:pointer}
.toolbar button:hover{border-color:var(--accent);color:var(--accent)}
.kinds{display:flex;gap:10px;flex-wrap:wrap;margin-left:auto}
.kinds label{display:flex;align-items:center;gap:5px;font-family:var(--mono);font-size:11px;color:var(--muted);cursor:pointer;user-select:none}
.kinds input{accent-color:var(--accent)}
.dot{display:inline-block;width:8px;height:8px;border-radius:50%;margin-right:4px;vertical-align:middle}
#stage{flex:1;position:relative;min-width:0;background:radial-gradient(circle at 30% 20%,#0e1a30 0%,#0a1020 60%)}
svg{width:100%;height:100%;display:block;cursor:grab}
svg.dragging{cursor:grabbing}
.edge{stroke:#3a5a8c;stroke-opacity:.5;fill:none}
.edge.dim{stroke-opacity:.06}
.edge.hot{stroke:var(--accent);stroke-opacity:.9}
.edge text{font-family:var(--mono);font-size:9px;fill:#9fb6da;paint-order:stroke;stroke:#0a1020;stroke-width:3px}
.node{cursor:pointer}
.node circle{stroke:#0a1020;stroke-width:1.2}
.node text{font-family:var(--mono);font-size:9px;fill:#c6d5ee;paint-order:stroke;stroke:#0a1020;stroke-width:3px;pointer-events:none;text-anchor:middle}
.node.dim{opacity:.16}
.node.hit circle{stroke:#fff;stroke-width:2}
.node.sel circle{stroke:#fff;stroke-width:2.4}
.node.nb circle{stroke:var(--warn);stroke-width:2}
aside{width:330px;flex:0 0 330px;border-left:1px solid var(--border);background:var(--panel);overflow:auto;padding:14px 16px}
aside h2{margin:0 0 8px;font-size:13px;color:var(--muted);font-weight:600;letter-spacing:.04em;text-transform:uppercase}
aside .name{font-size:16px;font-weight:700;margin:2px 0 2px}
aside .pkg{font-family:var(--mono);font-size:11px;color:var(--muted);word-break:break-all}
aside .kv{display:flex;justify-content:space-between;gap:10px;font-family:var(--mono);font-size:11.5px;padding:5px 0;border-bottom:1px dashed var(--border)}
aside .kv span:first-child{color:var(--muted)}
aside .kv span:last-child{text-align:right;word-break:break-all}
aside .sub{margin-top:16px;font-size:11px;color:var(--muted);letter-spacing:.04em;text-transform:uppercase}
aside .rel{display:flex;justify-content:space-between;gap:8px;font-family:var(--mono);font-size:11.5px;padding:4px 6px;border-radius:6px;cursor:pointer}
aside .rel:hover{background:rgba(87,224,214,.1)}
aside .rel b{color:var(--muted);font-weight:500}
aside .empty{color:var(--muted);font-size:12.5px;line-height:1.7}
aside .warn{color:var(--warn);font-size:12px;margin-top:10px;line-height:1.6}
#tip{position:absolute;pointer-events:none;background:#0b1426;border:1px solid var(--border-strong);border-radius:8px;padding:6px 9px;font-family:var(--mono);font-size:11px;display:none;z-index:5;max-width:320px;box-shadow:0 12px 30px rgba(0,0,0,.5)}
footer{padding:6px 18px;border-top:1px solid var(--border);font-size:11px;color:var(--muted);font-family:var(--mono);display:flex;gap:14px;flex-wrap:wrap}
@media(max-width:820px){
  main{flex-direction:column}
  aside{width:auto;flex:0 0 auto;max-height:38vh;border-left:0;border-top:1px solid var(--border)}
  .kinds{margin-left:0}
}
</style>
</head>
<body>
<header>
  <h1>CodeGraph 依赖图<span>codegraph report --html</span></h1>
  <div class="chips" id="chips"></div>
  <span id="gate" class="badge ok">gate</span>
</header>
<div class="toolbar">
  <input id="search" type="search" placeholder="搜索类型 / 包名（如 OrderService）" autocomplete="off">
  <button id="relayout" type="button">重新布局</button>
  <button id="fit" type="button">适应窗口</button>
  <div class="kinds" id="kinds"></div>
</div>
<main>
  <div id="stage">
    <svg id="svg" xmlns="http://www.w3.org/2000/svg">
      <g id="viewport">
        <g id="edges"></g>
        <g id="nodes"></g>
      </g>
    </svg>
    <div id="tip"></div>
  </div>
  <aside id="side"></aside>
</main>
<footer>
  <span id="foot-summary"></span>
  <span>静态分析（启发式口径，非运行时证明）· 数据内嵌于本文件，无外部请求</span>
</footer>
<script>
window.__CODEGRAPH__ = /*__DATA__*/null;
(function () {
  var DATA = window.__CODEGRAPH__ || {};
  var graph = DATA.graph || { nodes: [], edges: [] };
  var ov = DATA.overview || {};
  var nodes = graph.nodes || [];
  var edges = graph.edges || [];
  var byId = {};
  var NS = 'http://www.w3.org/2000/svg';
  var KIND_COLOR = { CLASS: '#57e0d6', INTERFACE: '#ffcd7e', ENUM: '#c792ea', RECORD: '#82aaff', ANNOTATION: '#f78c6c' };
  var KIND_LABEL = { CLASS: '类', INTERFACE: '接口', ENUM: '枚举', RECORD: 'record', ANNOTATION: '注解' };
  var ALL_KINDS = ['CALLS', 'EXTENDS', 'IMPLEMENTS', 'REFERENCES_TYPE', 'DISPATCHES_TO'];
  var active = {};
  var selected = null;
  var query = '';
  var scale = 1, tx = 0, ty = 0;

  nodes.forEach(function (n, i) {
    var a = (i / Math.max(1, nodes.length)) * Math.PI * 2;
    var rad = 120 + (i % 9) * 34;
    n.x = Math.cos(a) * rad;
    n.y = Math.sin(a) * rad;
    n.vx = 0; n.vy = 0;
    n.deg = (n['in'] || 0) + (n.out || 0);
    byId[n.id] = n;
  });
  edges.forEach(function (e) { e.s = byId[e.from]; e.t = byId[e.to]; });
  ALL_KINDS.forEach(function (k) { active[k] = true; });

  function esc(s) {
    return String(s == null ? '' : s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
  }
  function shortPkg(p) { var parts = String(p || '').split('.'); return parts.length <= 2 ? parts.join('.') : parts.slice(-2).join('.'); }

  // ---------- force layout ----------
  function layout(iterations) {
    for (var it = 0; it < iterations; it++) {
      var alpha = Math.max(0.08, 1 - it / iterations);
      var i, j, a, b, dx, dy, d, d2, f, fx, fy;
      for (i = 0; i < nodes.length; i++) {
        a = nodes[i];
        a.vx -= a.x * 0.0045 * alpha;
        a.vy -= a.y * 0.0045 * alpha;
      }
      for (i = 0; i < nodes.length; i++) {
        a = nodes[i];
        for (j = i + 1; j < nodes.length; j++) {
          b = nodes[j];
          dx = a.x - b.x; dy = a.y - b.y;
          d2 = dx * dx + dy * dy; if (d2 < 1) d2 = 1;
          d = Math.sqrt(d2);
          f = 2600 * alpha / d2;
          if (f > 18) f = 18;
          fx = dx / d * f; fy = dy / d * f;
          a.vx += fx; a.vy += fy; b.vx -= fx; b.vy -= fy;
        }
      }
      for (i = 0; i < edges.length; i++) {
        var e = edges[i];
        if (!e.s || !e.t) continue;
        dx = e.t.x - e.s.x; dy = e.t.y - e.s.y;
        d = Math.sqrt(dx * dx + dy * dy) || 1;
        var target = 115 + 26 * Math.min(3, Math.log(e.weight + 1));
        f = (d - target) * 0.012 * alpha;
        fx = dx / d * f; fy = dy / d * f;
        e.s.vx += fx; e.s.vy += fy; e.t.vx -= fx; e.t.vy -= fy;
      }
      for (i = 0; i < nodes.length; i++) {
        a = nodes[i];
        a.vx *= 0.82; a.vy *= 0.82;
        a.x += a.vx; a.y += a.vy;
      }
    }
  }

  // ---------- render ----------
  function edgeVisible(e) {
    if (!e.s || !e.t) return false;
    var ks = Object.keys(e.kinds || {});
    for (var i = 0; i < ks.length; i++) { if (active[ks[i]]) return true; }
    return false;
  }
  function edgeTitle(e) {
    return e.from + ' → ' + e.to + '  ' + Object.keys(e.kinds || {}).map(function (k) { return k + '×' + e.kinds[k]; }).join(' ');
  }
  function edgeWidth(w) { return Math.min(5, 0.8 + Math.log(w + 1) * 0.9); }
  function nodeR(n) { return 4.5 + Math.min(12, Math.sqrt(n.deg) * 1.7); }

  function draw() {
    var svg = document.getElementById('svg');
    var gEdges = document.getElementById('edges');
    var gNodes = document.getElementById('nodes');
    var em = [], nm = [];
    edges.forEach(function (e, i) {
      if (!e.s || !e.t || !edgeVisible(e)) return;
      em.push('<line class="edge" data-e="' + i + '" x1="' + e.s.x.toFixed(1) + '" y1="' + e.s.y.toFixed(1) +
        '" x2="' + e.t.x.toFixed(1) + '" y2="' + e.t.y.toFixed(1) + '" stroke-width="' + edgeWidth(e.weight).toFixed(2) + '"></line>');
    });
    nodes.forEach(function (n, i) {
      var col = KIND_COLOR[n.kind] || '#8aa4c8';
      nm.push('<g class="node" data-n="' + esc(n.id) + '"><circle cx="' + n.x.toFixed(1) + '" cy="' + n.y.toFixed(1) +
        '" r="' + nodeR(n).toFixed(1) + '" fill="' + col + '"></circle><text x="' + n.x.toFixed(1) + '" y="' +
        (n.y + nodeR(n) + 10).toFixed(1) + '">' + esc(n.name) + '</text></g>');
    });
    gEdges.innerHTML = em.join('');
    gNodes.innerHTML = nm.join('');
    applyView();
    applyHighlight();
  }
  function applyView() {
    document.getElementById('viewport').setAttribute('transform', 'translate(' + tx.toFixed(1) + ',' + ty.toFixed(1) + ') scale(' + scale.toFixed(3) + ')');
  }
  function fit() {
    var minX = 1e9, minY = 1e9, maxX = -1e9, maxY = -1e9;
    nodes.forEach(function (n) {
      minX = Math.min(minX, n.x); maxX = Math.max(maxX, n.x);
      minY = Math.min(minY, n.y); maxY = Math.max(maxY, n.y);
    });
    if (!nodes.length) { scale = 1; tx = 0; ty = 0; applyView(); return; }
    var box = document.getElementById('stage').getBoundingClientRect();
    var w = Math.max(1, maxX - minX + 160), h = Math.max(1, maxY - minY + 160);
    scale = Math.min(1.6, Math.max(0.12, Math.min(box.width / w, box.height / h)));
    tx = box.width / 2 - (minX + maxX) / 2 * scale;
    ty = box.height / 2 - (minY + maxY) / 2 * scale;
    applyView();
  }

  // ---------- highlighting ----------
  function applyHighlight() {
    var selSet = null, nbSet = null;
    if (selected) {
      selSet = {}; nbSet = {};
      selSet[selected] = true;
      edges.forEach(function (e) {
        if (!e.s || !e.t) return;
        if (e.from === selected) nbSet[e.to] = true;
        if (e.to === selected) nbSet[e.from] = true;
      });
    }
    var q = query.trim().toLowerCase();
    var hit = 0;
    Array.prototype.forEach.call(document.querySelectorAll('.node'), function (el) {
      var id = el.getAttribute('data-n');
      var n = byId[id];
      var cls = 'node';
      if (selSet) {
        if (selSet[id]) cls += ' sel';
        else if (nbSet[id]) cls += ' nb';
        else cls += ' dim';
      }
      if (q) {
        var isHit = id.toLowerCase().indexOf(q) >= 0 || String(n.name).toLowerCase().indexOf(q) >= 0 || String(n.pkg).toLowerCase().indexOf(q) >= 0;
        if (isHit) { cls += ' hit'; hit++; }
        else if (!selSet || !selSet[id]) cls += ' dim';
      }
      el.setAttribute('class', cls);
    });
    Array.prototype.forEach.call(document.querySelectorAll('.edge'), function (el) {
      var e = edges[Number(el.getAttribute('data-e'))];
      var cls = 'edge';
      if (selSet) {
        if (e.from === selected || e.to === selected) cls += ' hot';
        else cls += ' dim';
      }
      el.setAttribute('class', cls);
    });
    var st = document.getElementById('search');
    if (q && st) st.title = hit + ' 个匹配';
  }

  // ---------- inspector ----------
  function renderSide() {
    var side = document.getElementById('side');
    if (!selected) {
      var tr = graph.truncated ? '<div class="warn">图中仅显示度数最高的 ' + nodes.length + ' 个类型（共 ' + graph.totalTypes + ' 个）；完整数据见 report 输出。</div>' : '';
      side.innerHTML = '<h2>依赖图</h2><div class="empty">点击任意节点查看它的包、文件位置、复杂度与出入依赖；' +
        '顶部搜索框可高亮匹配类型，右上角可切换边类型。</div>' +
        '<div class="kv"><span>图中类型</span><span>' + nodes.length + ' / ' + (graph.totalTypes || nodes.length) + '</span></div>' +
        '<div class="kv"><span>图中依赖边</span><span>' + edges.length + '</span></div>' +
        '<div class="kv"><span>缩放</span><span>' + Math.round(scale * 100) + '%</span></div>' + tr;
      return;
    }
    var n = byId[selected];
    if (!n) { side.innerHTML = ''; return; }
    var outs = [], ins = [];
    edges.forEach(function (e) {
      if (e.from === selected) outs.push(e);
      if (e.to === selected) ins.push(e);
    });
    function sortW(a, b) { return b.weight - a.weight; }
    outs.sort(sortW); ins.sort(sortW);
    function relHtml(list, dir) {
      if (!list.length) return '<div class="empty">（无）</div>';
      return list.slice(0, 14).map(function (e) {
        var other = byId[dir === 'out' ? e.to : e.from];
        var ks = Object.keys(e.kinds || {}).map(function (k) { return k.replace('_TYPE', '') + '×' + e.kinds[k]; }).join(' ');
        return '<div class="rel" data-jump="' + esc(other ? other.id : '') + '"><span>' + esc(other ? other.name : (dir === 'out' ? e.to : e.from)) +
          '</span><b>' + esc(ks) + ' · ' + e.weight + '</b></div>';
      }).join('') + (list.length > 14 ? '<div class="empty">… 另有 ' + (list.length - 14) + ' 条</div>' : '');
    }
    side.innerHTML = '<h2>类型详情</h2>' +
      '<div class="name">' + esc(n.name) + '</div><div class="pkg">' + esc(n.id) + '</div>' +
      '<div class="kv"><span>类型</span><span>' + esc((KIND_LABEL[n.kind] || n.kind) + ' (' + n.kind + ')') + '</span></div>' +
      '<div class="kv"><span>包</span><span>' + esc(n.pkg) + '</span></div>' +
      '<div class="kv"><span>位置</span><span>' + esc(n.file) + ':' + esc(n.line) + '</span></div>' +
      '<div class="kv"><span>复杂度</span><span>' + esc(n.complexity) + '</span></div>' +
      '<div class="kv"><span>出依赖 / 入依赖</span><span>' + outs.length + ' 出 · ' + ins.length + ' 入（' + n.out + ' / ' + n['in'] + ' 边）</span></div>' +
      '<div class="sub">依赖（out →）</div>' + relHtml(outs, 'out') +
      '<div class="sub">被依赖（in ←）</div>' + relHtml(ins, 'in');
  }

  // ---------- events ----------
  var svg = document.getElementById('svg');
  var dragging = false, lastX = 0, lastY = 0;
  svg.addEventListener('wheel', function (ev) {
    ev.preventDefault();
    var box = svg.getBoundingClientRect();
    var mx = ev.clientX - box.left, my = ev.clientY - box.top;
    var k = Math.exp(-ev.deltaY * 0.0012);
    var ns = Math.min(5, Math.max(0.08, scale * k));
    var r = ns / scale;
    tx = mx - (mx - tx) * r;
    ty = my - (my - ty) * r;
    scale = ns;
    applyView();
  }, { passive: false });
  svg.addEventListener('mousedown', function (ev) {
    if (ev.target.closest && ev.target.closest('.node')) return;
    dragging = true; lastX = ev.clientX; lastY = ev.clientY;
    svg.classList.add('dragging');
  });
  window.addEventListener('mousemove', function (ev) {
    if (dragging) {
      tx += ev.clientX - lastX; ty += ev.clientY - lastY;
      lastX = ev.clientX; lastY = ev.clientY;
      applyView();
    }
    var tip = document.getElementById('tip');
    if (ev.target && ev.target.classList && ev.target.classList.contains('edge')) {
      var e = edges[Number(ev.target.getAttribute('data-e'))];
      if (e) {
        var stage = document.getElementById('stage').getBoundingClientRect();
        tip.style.display = 'block';
        tip.style.left = Math.min(stage.width - 330, ev.clientX - stage.left + 12) + 'px';
        tip.style.top = (ev.clientY - stage.top + 12) + 'px';
        tip.textContent = edgeTitle(e);
        return;
      }
    }
    tip.style.display = 'none';
  });
  window.addEventListener('mouseup', function () { dragging = false; svg.classList.remove('dragging'); });
  svg.addEventListener('click', function (ev) {
    var nodeEl = ev.target.closest ? ev.target.closest('.node') : null;
    if (nodeEl) {
      var id = nodeEl.getAttribute('data-n');
      selected = selected === id ? null : id;
      applyHighlight(); renderSide();
      return;
    }
    if (ev.target.classList && ev.target.classList.contains('edge')) return;
    selected = null; applyHighlight(); renderSide();
  });
  document.getElementById('search').addEventListener('input', function (ev) {
    query = ev.target.value || '';
    applyHighlight();
  });
  document.getElementById('relayout').addEventListener('click', function () {
    nodes.forEach(function (n, i) {
      var a = Math.random() * Math.PI * 2, r = 80 + Math.random() * 300;
      n.x = Math.cos(a) * r; n.y = Math.sin(a) * r; n.vx = 0; n.vy = 0;
    });
    layout(420); draw(); fit();
  });
  document.getElementById('fit').addEventListener('click', fit);
  document.getElementById('side').addEventListener('click', function (ev) {
    var el = ev.target.closest ? ev.target.closest('[data-jump]') : null;
    if (!el) return;
    var id = el.getAttribute('data-jump');
    if (byId[id]) { selected = id; applyHighlight(); renderSide(); }
  });

  // ---------- header / footer ----------
  function fmtNum(v) { return (v == null) ? '-' : Number(v).toLocaleString('en-US'); }
  function initChrome() {
    var scale = ov.scale || {}, cov = ov.coverage || {};
    var chips = [];
    chips.push('仓库 <b>' + esc((ov.repoRoot || '-').split('/').pop()) + '</b>');
    chips.push('文件 <b>' + fmtNum(scale.files) + '</b>');
    chips.push('符号 <b>' + fmtNum(scale.symbols) + '</b>');
    chips.push('边 <b>' + fmtNum(scale.edges) + '</b>');
    if (cov.exactRatio != null) chips.push('EXACT <b>' + esc(Math.round(cov.exactRatio * 1000) / 10) + '%</b>');
    chips.push('解析器 <b>' + esc(ov.resolverMode || 'auto') + '</b>');
    document.getElementById('chips').innerHTML = chips.map(function (c) { return '<span class="chip">' + c + '</span>'; }).join('');
    var gate = document.getElementById('gate');
    var checks = DATA.checks || [];
    if (checks.length) {
      var passed = checks.filter(function (c) { return c.ok; }).length;
      gate.textContent = (DATA.ok ? '门禁通过' : '门禁未通过') + ' ' + passed + '/' + checks.length;
      gate.className = 'badge ' + (DATA.ok ? 'ok' : 'bad');
      gate.title = checks.map(function (c) { return c.name + ' ' + c.op + ' ' + c.threshold + '（实际 ' + c.actual + '）' + (c.ok ? ' ✓' : ' ✗'); }).join('\\n');
    } else {
      gate.style.display = 'none';
    }
    var seen = {};
    nodes.forEach(function (n) { seen[n.kind] = true; });
    document.getElementById('kinds').innerHTML = Object.keys(KIND_COLOR).filter(function (k) { return seen[k]; }).map(function (k) {
      return '<span class="dot" style="background:' + KIND_COLOR[k] + '"></span>' + (KIND_LABEL[k] || k) + '&nbsp;&nbsp;';
    }).join('') + '<span style="width:12px"></span>' + ALL_KINDS.map(function (k) {
      return '<label><input type="checkbox" data-kind="' + k + '" checked>' + k + '</label>';
    }).join('');
    Array.prototype.forEach.call(document.querySelectorAll('#kinds input[data-kind]'), function (cb) {
      cb.addEventListener('change', function () {
        active[cb.getAttribute('data-kind')] = cb.checked;
        draw();
      });
    });
    document.getElementById('foot-summary').textContent = '生成于 ' + (DATA.generatedAt || '-') + ' · 图中类型 ' + nodes.length +
      '/' + (graph.totalTypes || nodes.length) + ' · 依赖边 ' + edges.length;
  }

  initChrome();
  renderSide();
  layout(nodes.length > 220 ? 180 : 380);
  draw();
  fit();
  window.addEventListener('resize', fit);
})();
</script>
</body>
</html>
""";
}
