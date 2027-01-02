/*! CAD 도면 면적 산출기 (cad-area) v1.0.0 — 순수 계산 코어
 *  · DXF(ASCII) 경량 파서 · 도형 기하 · 신발끈 면적/둘레 · 경사 보정 · 공제/배수/할증 집계
 *  · ② 내부 점 찍기용 평면 그래프(planar arrangement) 얼굴 추적
 *  · 브라우저 전역(CadCore)과 Node(module.exports) 양쪽에서 동작하는 UMD.
 *  · 이 파일은 외부 통신을 하지 않는다. 도면 데이터는 어디에도 전송되지 않는다.
 */
(function (root, factory) {
  if (typeof module === 'object' && module.exports) module.exports = factory();
  else root.CadCore = factory();
})(typeof self !== 'undefined' ? self : this, function () {
  'use strict';

  var VERSION = '1.0.0';
  var MATERIALS = ['알루미늄복합판넬', '징크', '세라믹 사이딩', '후레싱', '캐노피', '부자재/기타', '직접입력'];
  var UNIT_FACTORS = { mm: 1, cm: 10, m: 1000 }; // → mm
  var EPS = 1e-6;

  // ───────────────────────────── 기하 유틸 ─────────────────────────────

  function dist(ax, ay, bx, by) { return Math.hypot(bx - ax, by - ay); }

  /** signed shoelace area (mm²). CCW 양수. */
  function polygonArea(points) {
    var s = 0;
    for (var i = 0, n = points.length; i < n; i++) {
      var a = points[i], b = points[(i + 1) % n];
      s += a[0] * b[1] - b[0] * a[1];
    }
    return s / 2;
  }

  function polygonPerimeter(points, closed) {
    var s = 0, n = points.length;
    var lim = closed === false ? n - 1 : n;
    for (var i = 0; i < lim; i++) {
      var a = points[i], b = points[(i + 1) % n];
      s += dist(a[0], a[1], b[0], b[1]);
    }
    return s;
  }

  function pointInPolygon(x, y, points) {
    var inside = false;
    for (var i = 0, j = points.length - 1; i < points.length; j = i++) {
      var xi = points[i][0], yi = points[i][1], xj = points[j][0], yj = points[j][1];
      if (((yi > y) !== (yj > y)) && (x < (xj - xi) * (y - yi) / (yj - yi) + xi)) inside = !inside;
    }
    return inside;
  }

  /** 점이 다각형 경계(모서리) 위/근처인지 */
  function pointNearPolygonEdge(x, y, points, eps) {
    var e = eps == null ? 1e-6 : eps;
    for (var i = 0, n = points.length; i < n; i++) {
      var a = points[i], b = points[(i + 1) % n];
      if (distPointSegment(x, y, a[0], a[1], b[0], b[1]).d <= e) return true;
    }
    return false;
  }

  function distPointSegment(px, py, ax, ay, bx, by) {
    var dx = bx - ax, dy = by - ay;
    var l2 = dx * dx + dy * dy;
    var t = l2 === 0 ? 0 : ((px - ax) * dx + (py - ay) * dy) / l2;
    t = Math.max(0, Math.min(1, t));
    var qx = ax + t * dx, qy = ay + t * dy;
    return { d: dist(px, py, qx, qy), t: t, x: qx, y: qy };
  }

  function polygonCentroid(points) {
    var a = polygonArea(points);
    if (Math.abs(a) < 1e-9) {
      var sx = 0, sy = 0;
      for (var i = 0; i < points.length; i++) { sx += points[i][0]; sy += points[i][1]; }
      return [sx / points.length, sy / points.length];
    }
    var cx = 0, cy = 0;
    for (var j = 0, n = points.length; j < n; j++) {
      var p = points[j], q = points[(j + 1) % n];
      var f = p[0] * q[1] - q[0] * p[1];
      cx += (p[0] + q[0]) * f; cy += (p[1] + q[1]) * f;
    }
    return [cx / (6 * a), cy / (6 * a)];
  }

  function ensureCCW(points) {
    return polygonArea(points) < 0 ? points.slice().reverse() : points.slice();
  }

  /** LWPOLYLINE bulge(호)를 포함한 꼭짓점 목록 → 평탄화 꼭짓점 배열 */
  function flattenPolyline(points, closed, arcSegDeg) {
    var step = (arcSegDeg || 9) * Math.PI / 180;
    var out = [];
    var n = points.length;
    for (var i = 0; i < n; i++) {
      var p = points[i];
      var q = points[(i + 1) % n];
      var isLastOpen = (!closed && i === n - 1);
      if (!out.length) out.push([p.x, p.y]);
      var bulge = p.bulge || 0;
      if (isLastOpen || Math.abs(bulge) < 1e-9 || Math.hypot(q.x - p.x, q.y - p.y) < 1e-9) {
        if (!isLastOpen) out.push([q.x, q.y]);
        continue;
      }
      var arc = bulgeArcPoints(p.x, p.y, q.x, q.y, bulge, step);
      for (var k = 1; k < arc.length; k++) out.push(arc[k]);
    }
    // 닫힌 도형: 마지막 점 == 첫 점 중복 제거
    if (closed && out.length > 1) {
      var a = out[0], b = out[out.length - 1];
      if (Math.hypot(a[0] - b[0], a[1] - b[1]) < 1e-7) out.pop();
    }
    return out;
  }

  /** p1→p2 bulge 호(정수 bulge = 반시계) 위의 점들 (p1, p2 포함, 중간점 사이는 step 각도 이하) */
  function bulgeArcPoints(x1, y1, x2, y2, bulge, step) {
    var alpha = 4 * Math.atan(bulge); // signed sweep (CCW +)
    var dx = x2 - x1, dy = y2 - y1, L = Math.hypot(dx, dy);
    if (L < 1e-12) return [[x1, y1], [x2, y2]];
    var half = alpha / 2;
    var tanHalf = Math.tan(half);
    var h = Math.abs(tanHalf) < 1e-12 ? 0 : (L / 2) / tanHalf;
    // 왼쪽 수직 단위벡터 (진행방향 dx,dy 기준)
    var nx = -dy / L, ny = dx / L;
    var cx = (x1 + x2) / 2 + nx * h;
    var cy = (y1 + y2) / 2 + ny * h;
    var r = Math.hypot(x1 - cx, y1 - cy);
    var a0 = Math.atan2(y1 - cy, x1 - cx);
    var segs = Math.max(2, Math.ceil(Math.abs(alpha) / step));
    var pts = [[x1, y1]];
    for (var i = 1; i < segs; i++) {
      var a = a0 + alpha * (i / segs);
      pts.push([cx + r * Math.cos(a), cy + r * Math.sin(a)]);
    }
    pts.push([x2, y2]);
    return pts;
  }

  function circlePolygon(cx, cy, r, segments) {
    var n = segments || 72, pts = [];
    for (var i = 0; i < n; i++) {
      var a = (i / n) * Math.PI * 2;
      pts.push([cx + r * Math.cos(a), cy + r * Math.sin(a)]);
    }
    return pts;
  }

  function angleSweep(a0, a1, ccw) {
    var s = ((a1 - a0) % 360 + 360) % 360;
    if (!ccw) s = s === 0 ? -360 : s - 360;
    return s;
  }

  function arcPoints(cx, cy, r, a0Deg, a1Deg, ccw, step) {
    var sweep = angleSweep(a0Deg, a1Deg, ccw !== false) * Math.PI / 180;
    var segs = Math.max(2, Math.ceil(Math.abs(sweep) / step));
    var pts = [];
    for (var i = 0; i <= segs; i++) {
      var a = a0Deg * Math.PI / 180 + sweep * (i / segs);
      pts.push([cx + r * Math.cos(a), cy + r * Math.sin(a)]);
    }
    return pts;
  }

  function bboxOf(points) {
    var minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
    for (var i = 0; i < points.length; i++) {
      var p = points[i];
      if (p[0] < minX) minX = p[0]; if (p[0] > maxX) maxX = p[0];
      if (p[1] < minY) minY = p[1]; if (p[1] > maxY) maxY = p[1];
    }
    return { minX: minX, minY: minY, maxX: maxX, maxY: maxY };
  }

  // ───────────────────────────── DXF 파서 ─────────────────────────────

  /** DXF 문자열 → [code(number), value(string)] 목록 */
  function tokenizeDxf(text) {
    var lines = String(text).replace(/\r\n?/g, '\n').split('\n');
    var pairs = [];
    var i = 0;
    while (i + 1 < lines.length) {
      var raw = lines[i].trim();
      var code = parseInt(raw, 10);
      if (!/^-?\d+$/.test(raw) || isNaN(code)) { i++; continue; }
      pairs.push([code, lines[i + 1]]);
      i += 2;
    }
    return pairs;
  }

  function numOf(v) { var n = parseFloat(v); return isNaN(n) ? 0 : n; }

  /** MTEXT 서식 제거 */
  function cleanMText(s) {
    if (!s) return '';
    var t = String(s);
    t = t.replace(/\\P/g, '\n');
    t = t.replace(/\\~ /g, ' ');
    t = t.replace(/\\[ACcFfHhQqTtWw][^;\\]*;/g, '');
    t = t.replace(/\\[LlOoKk]/g, '');
    t = t.replace(/\{|\}/g, '');
    t = t.replace(/%%d/gi, '°').replace(/%%p/gi, '±').replace(/%%c/gi, 'Ø');
    t = t.replace(/\\[Uu]\+([0-9A-Fa-f]{4})/g, function (_, h) { return String.fromCharCode(parseInt(h, 16)); });
    t = t.replace(/\\S([^;]*);/g, function (_, x) { return x.replace(/\^/g, '/'); });
    return t.trim();
  }

  function decodeDxfBuffer(buf) {
    var u8 = buf instanceof Uint8Array ? buf : new Uint8Array(buf);
    try {
      var s = new TextDecoder('utf-8', { fatal: true }).decode(u8);
      if (s.indexOf('\uFFFD') === -1) return s;
    } catch (e) { /* UTF-8 아님 → EUC-KR/CP949 시도 */ }
    try { return new TextDecoder('euc-kr').decode(u8); } catch (e2) { /* ignore */ }
    return new TextDecoder('utf-8').decode(u8);
  }

  function parseDxf(text, unitFactor) {
    var scaleF = Number(unitFactor) > 0 ? Number(unitFactor) : 1; // 예: cm 도면 → 10 배 해서 내부 mm 정규화
    var pairs = tokenizeDxf(text);
    var doc = {
      version: '', codepage: '', insunits: 0, unitDetected: 'mm',
      layers: [], layerMap: {}, blocks: {}, entities: [], stats: {},
      bounds: { minX: 0, minY: 0, maxX: 0, maxY: 0 }, warnings: []
    };
    var i = 0, n = pairs.length;

    function readUntilZero(start) {
      var j = start;
      while (j < n && pairs[j][0] !== 0) j++;
      return j;
    }
    function getVal(g, code, idx) {
      var c = 0;
      for (var k = 0; k < g.length; k++) if (g[k][0] === code) { if (c === idx) return g[k][1]; c++; }
      return undefined;
    }

    // 1) 섹션 순회
    var section = null;
    while (i < n) {
      var p = pairs[i];
      if (p[0] === 0 && String(p[1]).trim() === 'SECTION') {
        var nm = pairs[i + 1] && pairs[i + 1][0] === 2 ? String(pairs[i + 1][1]).trim() : '';
        section = nm; i += 2; continue;
      }
      if (p[0] === 0 && String(p[1]).trim() === 'ENDSEC') { section = null; i++; continue; }

      if (section === 'HEADER') {
        if (p[0] === 9) {
          var varName = String(p[1]).trim();
          if (varName === '$ACADVER') doc.version = String(pairs[i + 1] ? pairs[i + 1][1] : '').trim();
          if (varName === '$DWGCODEPAGE') doc.codepage = String(pairs[i + 1] ? pairs[i + 1][1] : '').trim();
          if (varName === '$INSUNITS') doc.insunits = parseInt(pairs[i + 1] ? pairs[i + 1][1] : '0', 10) || 0;
        }
        i++; continue;
      }

      if (section === 'TABLES') {
        if (p[0] === 0 && String(p[1]).trim() === 'LAYER') {
          var end = readUntilZero(i + 1);
          var g = pairs.slice(i + 1, end);
          var lname = String(getVal(g, 2, 0) || '').trim();
          var aci = parseInt(getVal(g, 62, 0) || '7', 10);
          if (lname) { if (!doc.layerMap[lname]) { doc.layerMap[lname] = { name: lname, aci: aci || 7 }; doc.layers.push(doc.layerMap[lname]); } }
          i = end; continue;
        }
        i++; continue;
      }

      if (section === 'BLOCKS') {
        if (p[0] === 0 && String(p[1]).trim() === 'BLOCK') {
          var bend = readUntilZero(i + 1);
          var bg = pairs.slice(i + 1, bend);
          var bname = String(getVal(bg, 2, 0) || '').trim();
          var bbase = [numOf(getVal(bg, 10, 0) || 0), numOf(getVal(bg, 20, 0) || 0)];
          var j = bend;
          var bents = [];
          while (j < n) {
            if (pairs[j][0] === 0) {
              var t = String(pairs[j][1]).trim();
              if (t === 'ENDBLK') { var e2 = readUntilZero(j + 1); j = e2; break; }
              if (t === 'BLOCK') break;
              var e = parseEntityAt(pairs, j);
              if (e && e.entity) bents.push(e.entity);
              j = e ? e.next : j + 1;
              continue;
            }
            j++;
          }
          if (bname) doc.blocks[bname.toUpperCase()] = { name: bname, base: bbase, entities: bents };
          i = j; continue;
        }
        i++; continue;
      }

      if (section === 'ENTITIES') {
        if (p[0] === 0) {
          var res = parseEntityAt(pairs, i);
          if (res && res.entity) doc.entities.push(res.entity);
          i = res ? res.next : i + 1;
          continue;
        }
        i++; continue;
      }
      i++;
    }

    // 2) INSERT(블록 참조) 전개 + 엔티티 마무리(평탄화)
    var expanded = [];
    doc.entities.forEach(function (e) { expandEntity(e, doc, expanded, 0, null); });
    doc.entities = [];

    var layersSeen = {};
    doc.layers.forEach(function (l) { layersSeen[l.name] = true; });

    var stats = { total: 0, byType: {}, ignored: 0 };
    var mnx = Infinity, mny = Infinity, mxx = -Infinity, mxy = -Infinity;
    function addBound(x, y) { if (!isFinite(x) || !isFinite(y)) return; if (x < mnx) mnx = x; if (x > mxx) mxx = x; if (y < mny) mny = y; if (y > mxy) mxy = y; }

    var finalList = [];
    expanded.forEach(function (e) {
      if (!e.layer) e.layer = '0';
      if (!layersSeen[e.layer]) { layersSeen[e.layer] = true; doc.layerMap[e.layer] = { name: e.layer, aci: 7 }; doc.layers.push(doc.layerMap[e.layer]); }
      if (scaleF !== 1) scaleEntityInPlace(e, scaleF);
      finalizeEntity(e);
      if (e.type === 'unsupported') { stats.ignored++; return; }
      finalList.push(e);
      stats.total++;
      stats.byType[e.type] = (stats.byType[e.type] || 0) + 1;
      if (e.bbox) { addBound(e.bbox.minX, e.bbox.minY); addBound(e.bbox.maxX, e.bbox.maxY); }
    });
    doc.entities = finalList;

    if (isFinite(mnx)) doc.bounds = { minX: mnx, minY: mny, maxX: mxx, maxY: mxy };
    stats.layers = doc.layers.length;
    doc.stats = stats;

    // 단위 추정: INSUNITS 4=mm 5=cm 6=m, 0=unitless → 기본 mm
    doc.unitDetected = ({ 4: 'mm', 5: 'cm', 6: 'm' })[doc.insunits] || 'mm';
    return doc;
  }

  /** i 위치의 "0 XXX" 엔티티부터 다음 "0" 전까지 파싱 */
  function parseEntityAt(pairs, start) {
    var type = String(pairs[start][1]).trim().toUpperCase();
    var end = start + 1;
    while (end < pairs.length && pairs[end][0] !== 0) end++;
    var g = pairs.slice(start + 1, end);
    var layer = String(firstVal(g, 8) || '0').trim();
    var e = null;

    function V(code, idx) { return numOf(getVal(g, code, idx || 0)); }
    function S(code, idx) { return getVal(g, code, idx || 0); }

    if (type === 'LINE') {
      e = { type: 'line', layer: layer, x1: V(10), y1: V(20), x2: V(11), y2: V(21) };
    } else if (type === 'CIRCLE') {
      e = { type: 'circle', layer: layer, cx: V(10), cy: V(20), r: V(40) };
    } else if (type === 'ARC') {
      e = { type: 'arc', layer: layer, cx: V(10), cy: V(20), r: V(40), a0: V(50), a1: V(51) };
    } else if (type === 'TEXT' || type === 'ATTDEF') {
      e = { type: 'text', layer: layer, x: V(10), y: V(20), height: V(40) || 200, text: cleanText(S(1, 0) || ''), rot: V(50) };
    } else if (type === 'MTEXT') {
      var chunks = '';
      for (var k = 0; k < g.length; k++) if (g[k][0] === 3) chunks += g[k][1];
      chunks += S(1, 0) || '';
      e = { type: 'text', layer: layer, x: V(10), y: V(20), height: V(40) || 200, text: cleanMText(chunks), rot: V(50) };
    } else if (type === 'LWPOLYLINE') {
      var pts = [], closed = (Math.round(V(70)) & 1) === 1;
      var cur = null;
      for (var k2 = 0; k2 < g.length; k2++) {
        var c = g[k2][0];
        if (c === 10) { cur = { x: numOf(g[k2][1]), y: 0, bulge: 0 }; pts.push(cur); }
        else if (c === 20 && cur) { cur.y = numOf(g[k2][1]); }
        else if (c === 42 && cur) { cur.bulge = numOf(g[k2][1]); }
      }
      e = { type: 'polyline', source: 'LWPOLYLINE', layer: layer, points: pts, closed: closed };
    } else if (type === 'POLYLINE') {
      var pclosed = (Math.round(V(70)) & 1) === 1;
      var vpts = [];
      var j = end;
      while (j < pairs.length) {
        if (pairs[j][0] === 0) {
          var t = String(pairs[j][1]).trim().toUpperCase();
          if (t === 'VERTEX') {
            var ve = j + 1; while (ve < pairs.length && pairs[ve][0] !== 0) ve++;
            var vg = pairs.slice(j + 1, ve);
            vpts.push({ x: numOf(firstVal(vg, 10)), y: numOf(firstVal(vg, 20)), bulge: numOf(firstVal(vg, 42) || 0) });
            j = ve; continue;
          }
          if (t === 'SEQEND') { var se = j + 1; while (se < pairs.length && pairs[se][0] !== 0) se++; j = se; break; }
          break;
        }
        j++;
      }
      e = { type: 'polyline', source: 'POLYLINE', layer: layer, points: vpts, closed: pclosed };
      return { entity: e, next: j };
    } else if (type === 'HATCH') {
      e = parseHatch(g, layer);
      if (!e) return { entity: null, next: end };
    } else if (type === 'INSERT') {
      e = {
        type: 'insert', layer: layer, block: String(S(2, 0) || '').trim(),
        x: V(10), y: V(20), sx: numOr(S(41, 0), 1), sy: numOr(S(42, 0), 1), rot: V(50)
      };
    } else if (type === 'ELLIPSE') {
      var cx = V(10), cy = V(20), mx = V(11), my = V(21), ratio = numOr(S(40, 0), 1);
      var p0 = V(41), p1 = V(42);
      if (S(41, 0) === undefined) p0 = 0; if (S(42, 0) === undefined) p1 = Math.PI * 2;
      var a = Math.atan2(my, mx), major = Math.hypot(mx, my), minor = major * ratio;
      var sweepE = p1 - p0; var segsE = Math.max(8, Math.ceil(Math.abs(sweepE) / (6 * Math.PI / 180)));
      var flatE = [];
      for (var ie = 0; ie <= segsE; ie++) {
        var th = p0 + sweepE * (ie / segsE);
        var ex = cx + mx * Math.cos(th) - my * ratio * Math.sin(th) * (minor / (major * ratio || 1));
        ex = cx + major * Math.cos(th) * Math.cos(a) - minor * Math.sin(th) * Math.sin(a);
        var ey = cy + major * Math.cos(th) * Math.sin(a) + minor * Math.sin(th) * Math.cos(a);
        flatE.push([ex, ey]);
      }
      e = { type: 'path', source: 'ELLIPSE', layer: layer, flat: flatE, closed: Math.abs(Math.abs(sweepE) - Math.PI * 2) < 1e-3 };
    } else if (type === 'SPLINE') {
      var ctrl = [];
      for (var ks = 0; ks < g.length; ks++) {
        if (g[ks][0] === 10) ctrl.push([numOf(g[ks][1]), 0]);
        else if (g[ks][0] === 20 && ctrl.length) ctrl[ctrl.length - 1][1] = numOf(g[ks][1]);
      }
      e = { type: 'path', source: 'SPLINE', layer: layer, flat: ctrl, closed: Math.round(V(70)) & 1 ? true : false, approx: true };
    } else if (type === 'SOLID' || type === 'TRACE' || type === '3DFACE') {
      var sp = [[V(10), V(20)], [V(11), V(21)], [V(12), V(22)], [V(13), V(23)]].filter(function (p) { return isFinite(p[0]) && isFinite(p[1]); });
      if (type === 'SOLID' && sp.length === 4) { var tmp = sp[2]; sp[2] = sp[3]; sp[3] = tmp; }
      e = { type: 'path', source: type, layer: layer, flat: sp, closed: true, fill: true };
    } else if (type === 'POINT') {
      e = { type: 'point', layer: layer, x: V(10), y: V(20) };
    } else {
      e = { type: 'unsupported', source: type, layer: layer };
    }
    return { entity: e, next: end };
  }

  function numOr(v, d) { var n = parseFloat(v); return isNaN(n) ? d : n; }
  function firstVal(g, code) { for (var k = 0; k < g.length; k++) if (g[k][0] === code) return g[k][1]; return undefined; }
  function getVal(g, code, idx) { var c = 0; for (var k = 0; k < g.length; k++) if (g[k][0] === code) { if (c === idx) return g[k][1]; c++; } return undefined; }
  function cleanText(s) { return String(s).replace(/%%d/gi, '°').replace(/%%p/gi, '±').replace(/%%c/gi, 'Ø').trim(); }

  function parseHatch(g, layer) {
    var solid = parseInt(firstVal(g, 70) || '1', 10) === 1;
    var pattern = String(firstVal(g, 2) || '').trim();
    // 91 이후부터 경로를 순서대로 읽는다
    var startIdx = -1;
    for (var k = 0; k < g.length; k++) if (g[k][0] === 91) { startIdx = k; break; }
    if (startIdx < 0) return { type: 'hatch', layer: layer, solid: solid, pattern: pattern, loops: [] };
    var npaths = parseInt(g[startIdx][1], 10) || 0;
    var idx = startIdx + 1;
    var loops = [];

    function nextGroup(codeWanted) { while (idx < g.length && g[idx][0] !== codeWanted) idx++; return idx < g.length ? g[idx++] : null; }

    for (var pi = 0; pi < npaths && idx < g.length; pi++) {
      // 92 찾기
      while (idx < g.length && g[idx][0] !== 92) idx++;
      if (idx >= g.length) break;
      var flags = parseInt(g[idx][1], 10) || 0; idx++;
      if (flags & 2) {
        // polyline 경로: 72 hasbulge, 73 closed, 93 nverts
        var hasBulge = 0, isClosed = 1, nv = 0;
        while (idx < g.length) {
          var c = g[idx][0];
          if (c === 72) hasBulge = parseInt(g[idx][1], 10) || 0;
          else if (c === 73) isClosed = parseInt(g[idx][1], 10) || 0;
          else if (c === 93) { nv = parseInt(g[idx][1], 10) || 0; idx++; break; }
          else if (c === 97) break;
          idx++;
        }
        var pts = [], cur = null, yCount = 0;
        while (idx < g.length && yCount < nv) {
          var cc = g[idx][0];
          if (cc === 10) { cur = { x: numOf(g[idx][1]), y: 0, bulge: 0 }; pts.push(cur); }
          else if (cc === 20 && cur) { cur.y = numOf(g[idx][1]); yCount++; }
          else if (cc === 42 && cur && hasBulge) { cur.bulge = numOf(g[idx][1]); }
          else if (cc === 97 || cc === 92 || cc === 75) break;
          idx++;
        }
        // 97 소스 객체 수 건너뛰기 + 330 들
        while (idx < g.length && g[idx][0] !== 97 && g[idx][0] !== 92 && g[idx][0] !== 75) idx++;
        if (idx < g.length && g[idx][0] === 97) { idx++; while (idx < g.length && g[idx][0] === 330) idx++; }
        if (pts.length >= 3) loops.push(flattenPolyline(pts, isClosed !== 0));
      } else {
        // edge 경로: 93 nedges
        while (idx < g.length && g[idx][0] !== 93) { if (g[idx][0] === 92) break; idx++; }
        var ne = 0;
        if (idx < g.length && g[idx][0] === 93) { ne = parseInt(g[idx][1], 10) || 0; idx++; }
        var loop = [];
        for (var eI = 0; eI < ne && idx < g.length; eI++) {
          while (idx < g.length && g[idx][0] !== 72) idx++;
          if (idx >= g.length) break;
          var et = parseInt(g[idx][1], 10) || 0; idx++;
          var edgePts = [];
          if (et === 1) { // line
            var sx = 0, sy = 0, ex = 0, ey = 0;
            while (idx < g.length) {
              var c1 = g[idx][0];
              if (c1 === 10) sx = numOf(g[idx][1]); else if (c1 === 20) sy = numOf(g[idx][1]);
              else if (c1 === 11) ex = numOf(g[idx][1]); else if (c1 === 21) ey = numOf(g[idx][1]);
              else if (c1 === 72 || c1 === 97) break;
              idx++;
            }
            edgePts = [[sx, sy], [ex, ey]];
          } else if (et === 2) { // arc
            var acx = 0, acy = 0, ar = 0, sa = 0, ea = 0, accw = 1;
            while (idx < g.length) {
              var c2 = g[idx][0];
              if (c2 === 10) acx = numOf(g[idx][1]); else if (c2 === 20) acy = numOf(g[idx][1]);
              else if (c2 === 40) ar = numOf(g[idx][1]);
              else if (c2 === 50) sa = numOf(g[idx][1]); else if (c2 === 51) ea = numOf(g[idx][1]);
              else if (c2 === 73) accw = parseInt(g[idx][1], 10);
              else if (c2 === 72 || c2 === 97) break;
              idx++;
            }
            edgePts = arcPoints(acx, acy, ar, sa, ea, accw !== 0, 9 * Math.PI / 180);
          } else if (et === 3) { // ellipse
            var ecx = 0, ecy = 0, emx = 0, emy = 0, eratio = 1, es = 0, ee = Math.PI * 2, eccw = 1;
            while (idx < g.length) {
              var c3 = g[idx][0];
              if (c3 === 10) ecx = numOf(g[idx][1]); else if (c3 === 20) ecy = numOf(g[idx][1]);
              else if (c3 === 11) emx = numOf(g[idx][1]); else if (c3 === 21) emy = numOf(g[idx][1]);
              else if (c3 === 40) eratio = numOf(g[idx][1]);
              else if (c3 === 50) es = numOf(g[idx][1]); else if (c3 === 51) ee = numOf(g[idx][1]);
              else if (c3 === 73) eccw = parseInt(g[idx][1], 10);
              else if (c3 === 72 || c3 === 97) break;
              idx++;
            }
            var maj = Math.hypot(emx, emy), minr = maj * eratio, ang = Math.atan2(emy, emx);
            if (ee <= es) ee += Math.PI * 2;
            var segE = Math.max(6, Math.ceil((ee - es) / (8 * Math.PI / 180)));
            for (var q = 0; q <= segE; q++) {
              var tt = es + (ee - es) * (q / segE);
              edgePts.push([ecx + maj * Math.cos(tt) * Math.cos(ang) - minr * Math.sin(tt) * Math.sin(ang),
                ecy + maj * Math.cos(tt) * Math.sin(ang) + minr * Math.sin(tt) * Math.cos(ang)]);
            }
          } else if (et === 4) { // spline: 제어점 연결로 근사
            var sc = [];
            while (idx < g.length) {
              var c4 = g[idx][0];
              if (c4 === 72 || c4 === 97) break;
              if (c4 === 10) sc.push([numOf(g[idx][1]), 0]);
              else if (c4 === 20 && sc.length) sc[sc.length - 1][1] = numOf(g[idx][1]);
              idx++;
            }
            edgePts = sc;
          } else {
            while (idx < g.length && g[idx][0] !== 72 && g[idx][0] !== 97) idx++;
          }
          // 이어 붙이기 (공유 끝점 중복 제거)
          for (var pe = 0; pe < edgePts.length; pe++) {
            var pt = edgePts[pe];
            if (loop.length) {
              var last = loop[loop.length - 1];
              if (Math.abs(last[0] - pt[0]) < 1e-7 && Math.abs(last[1] - pt[1]) < 1e-7) continue;
            }
            loop.push([pt[0], pt[1]]);
          }
        }
        // 97 + 330 소스 객체
        while (idx < g.length && g[idx][0] !== 97 && g[idx][0] !== 92 && g[idx][0] !== 75) idx++;
        if (idx < g.length && g[idx][0] === 97) { idx++; while (idx < g.length && g[idx][0] === 330) idx++; }
        if (loop.length > 1) {
          var f0 = loop[0], fl = loop[loop.length - 1];
          if (Math.abs(f0[0] - fl[0]) < 1e-7 && Math.abs(f0[1] - fl[1]) < 1e-7) loop.pop();
        }
        if (loop.length >= 3) loops.push(loop);
      }
    }
    return { type: 'hatch', layer: layer, solid: solid, pattern: pattern, loops: loops };
  }

  /** INSERT 블록을 월드 좌표로 펼쳐 expanded에 push */
  function expandEntity(e, doc, expanded, depth, xf) {
    if (!e) return;
    if (e.type === 'insert') {
      if (depth > 4) return;
      var blk = doc.blocks[String(e.block || '').toUpperCase()];
      if (!blk) { doc.warnings.push('블록을 찾지 못함: ' + e.block); return; }
      var rot = (e.rot || 0) * Math.PI / 180, cs = Math.cos(rot), sn = Math.sin(rot);
      var sx = isFinite(e.sx) ? e.sx : 1, sy = isFinite(e.sy) ? e.sy : 1;
      var bx = blk.base[0], by = blk.base[1];
      // 로컬 변환: world = R * S * (p - base) + insert  (부모 변환 xf가 있으면 합성)
      var local = function (x, y) {
        var lx = (x - bx) * sx, ly = (y - by) * sy;
        var rx = lx * cs - ly * sn + e.x, ry = lx * sn + ly * cs + e.y;
        if (xf) return xf(rx, ry);
        return [rx, ry];
      };
      var rotLocal = function (r) { return (r || 0) + (e.rot || 0); };
      // 자식도 같은 INSERT 규칙을 쓰도록 "가짜" 월드 좌표로 펼친 뒤, 부모 xf가 있으면 마지막에 적용
      // 깊이 1단계까지만 xf 합성을 단순화하기 위해: 자식들을 임시 문서에 펼친 뒤 xf 적용
      var tmp = [];
      for (var i = 0; i < blk.entities.length; i++) {
        var child = blk.entities[i];
        var cloned = cloneEntity(child);
        applyAffine(cloned, function (x, y) {
          var lx = (x - bx) * sx, ly = (y - by) * sy;
          return [lx * cs - ly * sn + e.x, lx * sn + ly * cs + e.y];
        }, (e.rot || 0));
        if (cloned.type === 'insert') cloned._parentXf = null;
        expandEntity(cloned, doc, tmp, depth + 1, null);
      }
      for (var j = 0; j < tmp.length; j++) {
        if (xf) applyAffine(tmp[j], xf, 0);
        if (!tmp[j].layer || tmp[j].layer === '0') tmp[j].layer = e.layer || '0';
        else if (e.layer && e.layer !== '0') tmp[j].layer = e.layer; // BYBLOCK 대신 INSERT 레이어 우선(간단화)
        expanded.push(tmp[j]);
      }
      return;
    }
    if (xf) applyAffine(e, xf, 0);
    expanded.push(e);
  }

  function cloneEntity(e) {
    if (!e) return e;
    var c = {};
    for (var k in e) {
      if (!Object.prototype.hasOwnProperty.call(e, k)) continue;
      var v = e[k];
      if (Array.isArray(v)) c[k] = v.map(function (it) { return Array.isArray(it) ? it.slice() : (it && typeof it === 'object' ? Object.assign({}, it) : it); });
      else if (v && typeof v === 'object') c[k] = Object.assign({}, v);
      else c[k] = v;
    }
    return c;
  }

  /** 엔티티에 아핀 변환 (x,y)→f(x,y) 적용 (+ 텍스트 회전 누적) */
  function applyAffine(e, f, addRotDeg) {
    if (e.type === 'line') {
      var a = f(e.x1, e.y1), b = f(e.x2, e.y2); e.x1 = a[0]; e.y1 = a[1]; e.x2 = b[0]; e.y2 = b[1];
    } else if (e.type === 'circle') {
      var c = f(e.cx, e.cy); var per = f(e.cx + e.r, e.cy); e.cx = c[0]; e.cy = c[1]; e.r = dist(c[0], c[1], per[0], per[1]);
    } else if (e.type === 'arc') {
      var ca = f(e.cx, e.cy); var pa = f(e.cx + e.r, e.cy); e.cx = ca[0]; e.cy = ca[1]; e.r = dist(ca[0], ca[1], pa[0], pa[1]);
      e.a0 = (e.a0 || 0) + addRotDeg; e.a1 = (e.a1 || 0) + addRotDeg;
    } else if (e.type === 'polyline') {
      e.points.forEach(function (p) { var q = f(p.x, p.y); p.x = q[0]; p.y = q[1]; });
      if (e.points.length && Math.abs(addRotDeg) > 1e-9) { /* bulge 방향은 회전(반사 없음)에서 유지 */ }
    } else if (e.type === 'text') {
      var t = f(e.x, e.y); e.x = t[0]; e.y = t[1]; e.rot = (e.rot || 0) + addRotDeg;
    } else if (e.type === 'hatch') {
      e.loops = (e.loops || []).map(function (lp) { return lp.map(function (p) { return f(p[0], p[1]); }); });
    } else if (e.type === 'path') {
      e.flat = (e.flat || []).map(function (p) { return f(p[0], p[1]); });
    } else if (e.type === 'point') {
      var pp = f(e.x, e.y); e.x = pp[0]; e.y = pp[1];
    }
  }

  /** 단위 정규화: 엔티티 좌표·반지름·문자 높이를 배율만큼 곱한다 (파싱 직후, 평탄화 전) */
  function scaleEntityInPlace(e, f) {
    if (e.type === 'line') { e.x1 *= f; e.y1 *= f; e.x2 *= f; e.y2 *= f; }
    else if (e.type === 'circle') { e.cx *= f; e.cy *= f; e.r *= f; }
    else if (e.type === 'arc') { e.cx *= f; e.cy *= f; e.r *= f; }
    else if (e.type === 'polyline') { e.points.forEach(function (p) { p.x *= f; p.y *= f; }); }
    else if (e.type === 'text') { e.x *= f; e.y *= f; e.height *= f; }
    else if (e.type === 'hatch') { e.loops = (e.loops || []).map(function (lp) { return lp.map(function (p) { return [p[0] * f, p[1] * f]; }); }); }
    else if (e.type === 'path') { e.flat = (e.flat || []).map(function (p) { return [p[0] * f, p[1] * f]; }); }
    else if (e.type === 'point') { e.x *= f; e.y *= f; }
  }

  /** 평탄화·bbox 계산 (파싱 직후 1회) */
  function finalizeEntity(e) {
    if (e._done) return;
    e._done = true;
    if (e.type === 'line') {
      e.bbox = bboxOf([[e.x1, e.y1], [e.x2, e.y2]]);
    } else if (e.type === 'polyline') {
      e.flat = flattenPolyline(e.points, e.closed);
      e.bbox = e.flat.length ? bboxOf(e.flat) : null;
    } else if (e.type === 'circle') {
      e.bbox = { minX: e.cx - e.r, minY: e.cy - e.r, maxX: e.cx + e.r, maxY: e.cy + e.r };
      e.poly = circlePolygon(e.cx, e.cy, e.r, 72);
    } else if (e.type === 'arc') {
      e.flat = arcPoints(e.cx, e.cy, e.r, e.a0, e.a1, true, 8 * Math.PI / 180);
      e.bbox = bboxOf(e.flat);
    } else if (e.type === 'text') {
      var w = (e.text || '').length * e.height * 0.62, h = e.height;
      e.bbox = { minX: e.x, minY: e.y, maxX: e.x + w, maxY: e.y + h };
    } else if (e.type === 'hatch') {
      var all = [];
      e.loops.forEach(function (lp) { lp.forEach(function (p) { all.push(p); }); });
      e.bbox = all.length ? bboxOf(all) : null;
    } else if (e.type === 'path') {
      e.bbox = e.flat && e.flat.length ? bboxOf(e.flat) : null;
    } else if (e.type === 'point') {
      e.bbox = { minX: e.x - 1, minY: e.y - 1, maxX: e.x + 1, maxY: e.y + 1 };
    }
  }

  // ───────────────────────────── 단위·환산·계산 ─────────────────────────────

  function unitFactor(unit) { return UNIT_FACTORS[unit] || 1; }
  function mm2ToM2(mm2) { return mm2 / 1e6; }
  function mmToM(mm) { return mm / 1000; }

  /** 경사 설정 → {deg, factor, label, valid, error} */
  function slopeInfo(slope) {
    var s = slope || { mode: 'none' };
    if (s.mode === 'angle') {
      var deg = Number(s.angle);
      if (!isFinite(deg)) return { deg: 0, factor: 1, label: '수평 0°', valid: false, error: '경사각을 숫자로 입력해 주세요.' };
      if (deg < 0 || deg >= 85) return { deg: deg, factor: 1, label: deg + '°', valid: false, error: '경사각은 0° 이상 85° 미만이어야 합니다.' };
      var fac = 1 / Math.cos(deg * Math.PI / 180);
      return { deg: deg, factor: fac, label: '경사 ' + trimNum(deg) + '°', valid: true };
    }
    if (s.mode === 'ratio') {
      var run = Number(s.ratioRun), rise = Number(s.ratioRise);
      if (!isFinite(run) || !isFinite(rise) || run <= 0 || rise < 0) return { deg: 0, factor: 1, label: '기울기 비', valid: false, error: '기울기 비는 가로 > 0, 높이 ≥ 0 이어야 합니다.' };
      var d = Math.atan2(rise, run) * 180 / Math.PI;
      if (d >= 85) return { deg: d, factor: 1, label: '기울기 비', valid: false, error: '기울기가 너무 급합니다(85° 미만).' };
      var f2 = Math.sqrt(run * run + rise * rise) / run;
      return { deg: d, factor: f2, label: '경사 ' + trimNum(run) + ':' + trimNum(rise) + ' (' + d.toFixed(1) + '°)', valid: true };
    }
    return { deg: 0, factor: 1, label: '수평 0°', valid: true };
  }

  function trimNum(n) {
    var s = (Math.round(n * 100) / 100).toString();
    return s;
  }

  /** LWPOLYLINE 꼭짓점 목록의 정확한 길이(mm) — bulge 호는 호 길이(r·|α|)로 정확 계산 */
  function polylineLengthMm(points, closed) {
    var total = 0, n = points.length;
    if (n < 2) return 0;
    var lim = closed ? n : n - 1;
    for (var i = 0; i < lim; i++) {
      var p = points[i], q = points[(i + 1) % n];
      var chord = Math.hypot(q.x - p.x, q.y - p.y);
      var bulge = p.bulge || 0;
      if (Math.abs(bulge) > 1e-9 && chord > 1e-9) {
        var alpha = 4 * Math.atan(Math.abs(bulge));
        var half = alpha / 2;
        var s = Math.sin(half);
        total += Math.abs(s) < 1e-12 ? chord : chord * half / s; // r·α = (chord / 2sin(α/2))·α
      } else {
        total += chord;
      }
    }
    return total;
  }

  /** 평탄화 꼭짓점 배열([[x,y],...]) 의 직선 길이 합 */
  function flatLengthMm(flat, closed) {
    var total = 0, n = flat ? flat.length : 0;
    if (n < 2) return 0;
    var lim = closed ? n : n - 1;
    for (var i = 0; i < lim; i++) {
      var p = flat[i], q = flat[(i + 1) % n];
      total += Math.hypot(q[0] - p[0], q[1] - p[1]);
    }
    return total;
  }

  /** 엔티티 하나의 정확한 길이(mm). LINE·열린/닫힌 LWPOLYLINE(bulge 호 정확)·ARC·CIRCLE 정확, SPLINE/ELLIPSE는 근사 */
  function entityLengthMm(e) {
    if (!e) return 0;
    if (e.type === 'line') return Math.hypot(e.x2 - e.x1, e.y2 - e.y1);
    if (e.type === 'polyline') return polylineLengthMm(e.points || [], !!e.closed);
    if (e.type === 'circle') return 2 * Math.PI * e.r;
    if (e.type === 'arc') {
      var sweepDeg = angleSweep(e.a0, e.a1, true);
      return e.r * Math.abs(sweepDeg) * Math.PI / 180;
    }
    if (e.type === 'path') return flatLengthMm(e.flat || [], !!e.closed);
    if (e.type === 'hatch') { var t = 0; (e.loops || []).forEach(function (lp) { t += flatLengthMm(lp, true); }); return t; }
    return 0;
  }

  function itemMaterial(item) {
    if (item.material === '직접입력') return (item.customMaterial || '').trim() || '직접입력';
    return item.material || '부자재/기타';
  }

  /**
   * 항목 하나의 계산 결과.
   * 입력 꼭짓점은 mm 월드 좌표. 결과 면적은 ㎡, 둘레는 m.
   */
  function computeItem(item) {
    if (item && item.kind === 'linear') return computeLinearItem(item);
    var verts = item.vertices || [];
    var outerArea = verts.length >= 3 ? Math.abs(polygonArea(verts)) : 0;
    var holes = item.holes || [];
    var holesArea = 0, holesPerim = 0;
    for (var h = 0; h < holes.length; h++) {
      holesArea += Math.abs(polygonArea(holes[h]));
      holesPerim += polygonPerimeter(holes[h], true);
    }
    var outerPerim = verts.length >= 3 ? polygonPerimeter(verts, true) : 0;
    var netAreaMm2 = Math.max(0, outerArea - holesArea);
    var baseArea = mm2ToM2(netAreaMm2);           // 수평 투영 면적
    var perimeter = mmToM(outerPerim + holesPerim); // 1개당 둘레(m)
    var si = slopeInfo(item.slope);
    var count = Math.max(1, Math.round(Number(item.count) || 1));
    var sign = item.sign === -1 ? -1 : 1;
    var markup = Number(item.markup) || 0;
    var slopedArea = baseArea * si.factor;
    var appliedArea = sign * slopedArea * count;               // 부호 반영 면적
    var finalQty = appliedArea * (1 + markup / 100);           // 부호 반영 최종 물량
    return {
      kind: 'area',
      baseArea: baseArea, slopeDeg: si.deg, slopeFactor: si.factor, slopeLabel: si.label, slopeValid: si.valid, slopeError: si.error || '',
      slopedArea: slopedArea, count: count, sign: sign, markup: markup,
      appliedArea: appliedArea, finalQty: finalQty,
      perimeter: perimeter, perimeterTotal: perimeter * count,
      lengthMm: 0, lengthM: 0, lengthApplied: 0, lengthFinal: 0, widthMm: 0, useArea: false, developedArea: 0,
      materialName: itemMaterial(item)
    };
  }

  /** ④ 선 길이 / 전개면적 항목 계산 */
  function computeLinearItem(item) {
    var count = Math.max(1, Math.round(Number(item.count) || 1));
    var sign = item.sign === -1 ? -1 : 1;
    var markup = Number(item.markup) || 0;
    var lengthMm = Number(item.lengthMm);
    if (!isFinite(lengthMm) || lengthMm <= 0) {
      // 저장된 길이가 없으면 꼭짓점으로 직선 근사
      var pts = (item.vertices || []).map(function (p) { return { x: p[0], y: p[1], bulge: 0 }; });
      lengthMm = polylineLengthMm(pts, !!item.closed);
    }
    var lengthM = mmToM(lengthMm);
    var widthMm = Math.max(0, Number(item.widthMm) || 0);
    var useArea = !!item.useArea && widthMm > 0;
    var developedArea = useArea ? (lengthMm * widthMm) / 1e6 : 0; // 1개당 전개면적(㎡)
    var lengthApplied = sign * lengthM * count;
    var lengthFinal = lengthApplied * (1 + markup / 100);
    var appliedArea = sign * developedArea * count;
    var finalQty = appliedArea * (1 + markup / 100);
    return {
      kind: 'linear', useArea: useArea, widthMm: widthMm,
      baseArea: developedArea, slopeDeg: 0, slopeFactor: 1, slopeLabel: useArea ? '전개폭 ' + trimNum(widthMm) + 'mm' : '길이', slopeValid: true, slopeError: '',
      slopedArea: developedArea, developedArea: developedArea,
      count: count, sign: sign, markup: markup,
      appliedArea: appliedArea, finalQty: finalQty,
      perimeter: lengthM, perimeterTotal: lengthM * count,
      lengthMm: lengthMm, lengthM: lengthM, lengthApplied: lengthApplied, lengthFinal: lengthFinal,
      materialName: itemMaterial(item)
    };
  }

  /** 전체 집계 — 자재별·위치별 */
  function computeSummary(items) {
    var list = items || [];
    var mats = {}, matOrder = [], locs = {}, locOrder = [];
    var addTotal = 0, deductTotal = 0, netTotal = 0, finalTotal = 0;
    var lengthAdd = 0, lengthDeduct = 0, lengthNet = 0, lengthFinal = 0;
    var addCount = 0, deductCount = 0;

    function newRow(key) {
      return {
        key: key, add: 0, deduct: 0, net: 0, finalQty: 0, markupExtra: 0,
        lengthAdd: 0, lengthDeduct: 0, lengthNet: 0, lengthFinal: 0,
        countAdd: 0, countDeduct: 0, count: 0
      };
    }
    function row(map, order, key) {
      if (!map[key]) { map[key] = newRow(key); order.push(key); }
      return map[key];
    }

    list.forEach(function (it) {
      var c = computeItem(it);
      var mr = row(mats, matOrder, c.materialName);
      var lr = row(locs, locOrder, (it.location || '').trim() || '이름 없음');
      var isLinear = c.kind === 'linear';
      var hasArea = !isLinear || c.useArea;
      [mr, lr].forEach(function (r) {
        if (hasArea) {
          if (c.sign > 0) { r.add += c.slopedArea * c.count; r.countAdd++; }
          else { r.deduct += c.slopedArea * c.count; r.countDeduct++; }
          r.net += c.appliedArea;
          r.finalQty += c.finalQty;
        }
        if (isLinear) {
          if (c.sign > 0) r.lengthAdd += c.lengthM * c.count; else r.lengthDeduct += c.lengthM * c.count;
          r.lengthNet += c.lengthApplied;
          r.lengthFinal += c.lengthFinal;
        }
        r.count++;
      });
      mr.markupExtra += c.finalQty - c.appliedArea;
      lr.markupExtra += c.finalQty - c.appliedArea;
      if (hasArea) {
        if (c.sign > 0) { addTotal += c.slopedArea * c.count; addCount++; }
        else { deductTotal += c.slopedArea * c.count; deductCount++; }
        netTotal += c.appliedArea;
        finalTotal += c.finalQty;
      }
      if (isLinear) {
        if (c.sign > 0) lengthAdd += c.lengthM * c.count; else lengthDeduct += c.lengthM * c.count;
        lengthNet += c.lengthApplied;
        lengthFinal += c.lengthFinal;
      }
    });

    function finish(map, order) {
      return order.map(function (k) { var r = map[k]; r.markupExtra = r.finalQty - r.net; return r; });
    }
    return {
      materialRows: finish(mats, matOrder),
      locationRows: finish(locs, locOrder),
      addTotal: addTotal, deductTotal: deductTotal, netTotal: netTotal,
      markupExtra: finalTotal - netTotal, finalTotal: finalTotal,
      lengthAdd: lengthAdd, lengthDeduct: lengthDeduct, lengthNet: lengthNet, lengthFinal: lengthFinal,
      addCount: addCount, deductCount: deductCount, itemCount: list.length
    };
  }

  // ───────────────────────────── 닫힌 도형 후보(① 클릭 선택) ─────────────────────────────

  /** 해치 루프들을 바깥/구멍으로 정리 */
  function hatchLoopsToShapes(loops) {
    var infos = loops.filter(function (lp) { return lp && lp.length >= 3; }).map(function (lp, idx) {
      return { idx: idx, pts: lp, area: Math.abs(polygonArea(lp)), bbox: bboxOf(lp) };
    });
    infos.sort(function (a, b) { return b.area - a.area; });
    var outers = [];
    infos.forEach(function (info) {
      var host = null;
      for (var i = 0; i < outers.length; i++) {
        var o = outers[i];
        // info의 아무 점이나 o 안에 있으면 구멍
        var p = info.pts[0];
        if (pointInPolygon(p[0], p[1], o.pts) || pointInPolygon(o.pts[0][0], o.pts[0][1], info.pts)) { host = o; break; }
      }
      if (host) host.holes.push(info.pts);
      else outers.push({ pts: info.pts, holes: [], area: info.area });
    });
    return outers.map(function (o) {
      var holeArea = 0;
      o.holes.forEach(function (h) { holeArea += Math.abs(polygonArea(h)); });
      return { vertices: o.pts, holes: o.holes, area: Math.max(0, o.area - holeArea) };
    });
  }

  /** 클릭 선택 모드 후보: 닫힌 LWPOLYLINE/POLYLINE(호 포함), CIRCLE, HATCH, SOLID */
  function getPickCandidates(doc, hidden) {
    var out = [];
    var ents = doc.entities || [];
    for (var i = 0; i < ents.length; i++) {
      var e = ents[i];
      if (hidden && hidden[e.layer]) continue;
      if (e.type === 'polyline' && e.closed && e.flat && e.flat.length >= 3) {
        var a = Math.abs(polygonArea(e.flat));
        out.push({ key: 'e' + i, entityIndex: i, layer: e.layer, entityType: e.source || 'LWPOLYLINE', vertices: e.flat, holes: [], area: a, bbox: e.bbox, fill: true });
      } else if (e.type === 'circle' && e.r > 0) {
        var poly = e.poly || circlePolygon(e.cx, e.cy, e.r, 72);
        out.push({ key: 'e' + i, entityIndex: i, layer: e.layer, entityType: 'CIRCLE', vertices: poly, holes: [], area: Math.PI * e.r * e.r, bbox: e.bbox, fill: true });
      } else if (e.type === 'hatch') {
        var shapes = hatchLoopsToShapes(e.loops || []);
        shapes.forEach(function (s, si) {
          out.push({ key: 'e' + i + ':' + si, entityIndex: i, layer: e.layer, entityType: 'HATCH', vertices: s.vertices, holes: s.holes, area: s.area, bbox: bboxOf(s.vertices), fill: true });
        });
      } else if (e.type === 'path' && e.closed && e.fill && e.flat && e.flat.length >= 3) {
        out.push({ key: 'e' + i, entityIndex: i, layer: e.layer, entityType: e.source || 'SOLID', vertices: e.flat, holes: [], area: Math.abs(polygonArea(e.flat)), bbox: e.bbox, fill: true });
      }
    }
    return out;
  }

  /** 후보 안에 점이 있는지 (구멍 제외) */
  function candidateContains(cand, x, y) {
    var b = cand.bbox;
    if (b && (x < b.minX || x > b.maxX || y < b.minY || y > b.maxY)) return false;
    if (!pointInPolygon(x, y, cand.vertices)) return false;
    for (var h = 0; h < cand.holes.length; h++) if (pointInPolygon(x, y, cand.holes[h])) return false;
    return true;
  }

  /** ④ 선 길이 후보: LINE · 열린/닫힌 LWPOLYLINE · ARC · CIRCLE · SPLINE/ELLIPSE 경로 · HATCH 경계 */
  function getLinearCandidates(doc, hidden) {
    var out = [];
    var ents = doc.entities || [];
    function pushCand(i, e, typeName, flat, closed, exact, lengthMm) {
      if (!flat || flat.length < 2) return;
      out.push({ key: 'e' + i, entityIndex: i, layer: e.layer, entityType: typeName, flat: flat, closed: !!closed, exact: !!exact, lengthMm: lengthMm, bbox: e.bbox || bboxOf(flat) });
    }
    for (var i = 0; i < ents.length; i++) {
      var e = ents[i];
      if (hidden && hidden[e.layer]) continue;
      if (e.type === 'line') pushCand(i, e, 'LINE', [[e.x1, e.y1], [e.x2, e.y2]], false, true, entityLengthMm(e));
      else if (e.type === 'polyline') pushCand(i, e, e.source || 'LWPOLYLINE', e.flat, e.closed, true, entityLengthMm(e));
      else if (e.type === 'arc') pushCand(i, e, 'ARC', e.flat, false, true, entityLengthMm(e));
      else if (e.type === 'circle') pushCand(i, e, 'CIRCLE', e.poly || circlePolygon(e.cx, e.cy, e.r, 72), true, true, entityLengthMm(e));
      else if (e.type === 'path') pushCand(i, e, e.source || 'SPLINE', e.flat, e.closed, false, entityLengthMm(e));
      else if (e.type === 'hatch') { for (var h = 0; h < (e.loops || []).length; h++) pushCand(i, e, 'HATCH', e.loops[h], true, false, flatLengthMm(e.loops[h], true)); }
    }
    return out;
  }

  function distPointCandidate(cand, x, y) {
    var flat = cand.flat, n = flat.length;
    if (n < 2) return Infinity;
    if (cand.bbox && (x < cand.bbox.minX - 1 || x > cand.bbox.maxX + 1 || y < cand.bbox.minY - 1 || y > cand.bbox.maxY + 1)) {
      // bbox 밖이어도 가까울 수 있으니 여유 거리만큼은 통과시키지 않고 바로 거리 계산 생략
    }
    var lim = cand.closed ? n : n - 1;
    var best = Infinity;
    for (var i = 0; i < lim; i++) {
      var a = flat[i], b = flat[(i + 1) % n];
      var d = distPointSegment(x, y, a[0], a[1], b[0], b[1]).d;
      if (d < best) best = d;
    }
    return best;
  }

  /** 커서에서 가장 가까운 선 후보 (화면 반경 px 이내) */
  function findLinearCandidate(cands, x, y, radiusPx, scale) {
    var rW = radiusPx / scale;
    var best = null, bestD = rW;
    for (var i = 0; i < cands.length; i++) {
      var c = cands[i];
      var b = c.bbox;
      if (b && (x < b.minX - rW || x > b.maxX + rW || y < b.minY - rW || y > b.maxY + rW)) continue;
      var d = distPointCandidate(c, x, y);
      if (d <= bestD) { bestD = d; best = c; }
    }
    return best;
  }

  /** 점을 포함하는 후보 중 면적이 가장 작은 것(가장 안쪽) */
  function findPickCandidate(candidates, x, y) {
    var best = null;
    for (var i = 0; i < candidates.length; i++) {
      var c = candidates[i];
      if (candidateContains(c, x, y)) { if (!best || c.area < best.area) best = c; }
    }
    return best;
  }

  // ───────────────────────────── ② 내부 점 찍기: 평면 그래프(얼굴 추적) ─────────────────────────────

  /** 문서의 보이는 선분 목록 (LINE·폴리라인·호·원·해치 경계·기타 경로) */
  function collectSegments(doc, hidden) {
    var segs = [];
    var ents = doc.entities || [];
    function addPoly(pts, closed) {
      if (!pts || pts.length < 2) return;
      for (var i = 0; i < pts.length - 1; i++) segs.push({ x1: pts[i][0], y1: pts[i][1], x2: pts[i + 1][0], y2: pts[i + 1][1] });
      if (closed && pts.length > 2) { var a = pts[pts.length - 1], b = pts[0]; if (Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) > 1e-9) segs.push({ x1: a[0], y1: a[1], x2: b[0], y2: b[1] }); }
    }
    for (var i = 0; i < ents.length; i++) {
      var e = ents[i];
      if (hidden && hidden[e.layer]) continue;
      if (e.type === 'line') segs.push({ x1: e.x1, y1: e.y1, x2: e.x2, y2: e.y2 });
      else if (e.type === 'polyline') addPoly(e.flat, e.closed);
      else if (e.type === 'circle') addPoly(e.poly || circlePolygon(e.cx, e.cy, e.r, 48), true);
      else if (e.type === 'arc') addPoly(e.flat, false);
      else if (e.type === 'path') addPoly(e.flat, !!e.closed);
      else if (e.type === 'hatch') { for (var h = 0; h < (e.loops || []).length; h++) addPoly(e.loops[h], true); }
    }
    // 0길이 선분 제거
    return segs.filter(function (s) { return Math.hypot(s.x2 - s.x1, s.y2 - s.y1) > 1e-7; });
  }

  /** 평면 그래프 구축: 끝점 스냅(허용 오차) → 선분에 투영 → 교차점 분할 → 중복 간선 병합 → 얼굴 순회 */
  function buildPlanarGraph(docOrSegments, hidden, tolerance) {
    var t0 = (typeof performance !== 'undefined' && performance.now) ? performance.now() : Date.now();
    var raw = Array.isArray(docOrSegments) ? docOrSegments : collectSegments(docOrSegments, hidden);
    var tol = Math.max(0, Number(tolerance) || 0);
    var segs = raw.map(function (s) { return { x1: s.x1, y1: s.y1, x2: s.x2, y2: s.y2 }; });
    var warnings = [];

    // 1) 끝점 클러스터링
    var parent = [];
    function find(a) { while (parent[a] !== a) { parent[a] = parent[parent[a]]; a = parent[a]; } return a; }
    function union(a, b) { var ra = find(a), rb = find(b); if (ra !== rb) parent[rb] = ra; }
    var pts = [];
    segs.forEach(function (s, i) {
      pts.push([s.x1, s.y1, i, 0]); pts.push([s.x2, s.y2, i, 1]);
      parent.push(pts.length - 2); parent.push(pts.length - 1);
    });
    var np = pts.length;
    if (tol > 0) {
      var cell = Math.max(tol, 1e-6);
      var grid = new Map();
      function gk(ix, iy) { return ix + ',' + iy; }
      for (var i = 0; i < np; i++) {
        var p = pts[i]; var ix = Math.floor(p[0] / cell), iy = Math.floor(p[1] / cell);
        for (var dx = -1; dx <= 1; dx++) for (var dy = -1; dy <= 1; dy++) {
          var arr = grid.get(gk(ix + dx, iy + dy));
          if (!arr) continue;
          for (var q = 0; q < arr.length; q++) {
            var j = arr[q];
            if (Math.hypot(p[0] - pts[j][0], p[1] - pts[j][1]) <= tol) union(i, j);
          }
        }
        var key = gk(ix, iy); if (!grid.has(key)) grid.set(key, []); grid.get(key).push(i);
      }
    } else {
      var exact = new Map();
      for (var i2 = 0; i2 < np; i2++) {
        var key2 = Math.round(pts[i2][0] * 1e4) + ',' + Math.round(pts[i2][1] * 1e4);
        if (exact.has(key2)) union(i2, exact.get(key2)); else exact.set(key2, i2);
      }
    }
    // 클러스터 평균 좌표
    var sums = new Map();
    for (var i3 = 0; i3 < np; i3++) {
      var r = find(i3), s0 = sums.get(r) || { x: 0, y: 0, n: 0 };
      s0.x += pts[i3][0]; s0.y += pts[i3][1]; s0.n++; sums.set(r, s0);
    }
    var vpos = new Map();
    sums.forEach(function (s, r) { vpos.set(r, [s.x / s.n, s.y / s.n]); });
    for (var i4 = 0; i4 < np; i4++) {
      var rp = vpos.get(find(i4)); var sg = segs[pts[i4][2]];
      if (pts[i4][3] === 0) { sg.x1 = rp[0]; sg.y1 = rp[1]; } else { sg.x2 = rp[0]; sg.y2 = rp[1]; }
    }
    segs = segs.filter(function (s) { return Math.hypot(s.x2 - s.x1, s.y2 - s.y1) > 1e-7; });

    // 2) tol > 0: 꼭짓점을 근처 선분에 투영해 틈 닫기
    if (tol > 0 && segs.length <= 20000) {
      var vkeys = new Map();
      segs.forEach(function (s) {
        vkeys.set(Math.round(s.x1 * 1e3) + ',' + Math.round(s.y1 * 1e3), [s.x1, s.y1]);
        vkeys.set(Math.round(s.x2 * 1e3) + ',' + Math.round(s.y2 * 1e3), [s.x2, s.y2]);
      });
      var sgGrid = new Map(); var sCell = Math.max(tol * 4, 100);
      function sgKey(ix, iy) { return ix + ',' + iy; }
      segs.forEach(function (s, idx) {
        var minx = Math.floor((Math.min(s.x1, s.x2) - tol) / sCell), maxx = Math.floor((Math.max(s.x1, s.x2) + tol) / sCell);
        var miny = Math.floor((Math.min(s.y1, s.y2) - tol) / sCell), maxy = Math.floor((Math.max(s.y1, s.y2) + tol) / sCell);
        if ((maxx - minx + 1) * (maxy - miny + 1) > 4000) return;
        for (var gx = minx; gx <= maxx; gx++) for (var gy = miny; gy <= maxy; gy++) {
          var k = sgKey(gx, gy); if (!sgGrid.has(k)) sgGrid.set(k, []); sgGrid.get(k).push(idx);
        }
      });
      var moved = new Map();
      vkeys.forEach(function (p, key) {
        var list = sgGrid.get(sgKey(Math.floor(p[0] / sCell), Math.floor(p[1] / sCell)));
        if (!list) return;
        var best = null;
        for (var li = 0; li < list.length; li++) {
          var s = segs[list[li]];
          // 본인 끝점은 제외(이미 일치)
          if (Math.hypot(s.x1 - p[0], s.y1 - p[1]) < 1e-7 || Math.hypot(s.x2 - p[0], s.y2 - p[1]) < 1e-7) continue;
          var dp = distPointSegment(p[0], p[1], s.x1, s.y1, s.x2, s.y2);
          if (dp.d > 1e-9 && dp.d <= tol && dp.t > 1e-6 && dp.t < 1 - 1e-6) {
            if (!best || dp.d < best.d) best = { d: dp.d, x: dp.x, y: dp.y };
          }
        }
        if (best) moved.set(key, [best.x, best.y]);
      });
      if (moved.size) {
        segs.forEach(function (s) {
          var k1 = Math.round(s.x1 * 1e3) + ',' + Math.round(s.y1 * 1e3);
          var k2 = Math.round(s.x2 * 1e3) + ',' + Math.round(s.y2 * 1e3);
          if (moved.has(k1)) { var m1 = moved.get(k1); s.x1 = m1[0]; s.y1 = m1[1]; }
          if (moved.has(k2)) { var m2 = moved.get(k2); s.x2 = m2[0]; s.y2 = m2[1]; }
        });
      }
    }

    // 3) 교차·T자 분할
    var n = segs.length;
    var splits = [];
    for (var a = 0; a < n; a++) splits.push([]);
    var e2 = 1e-6;
    // 공간 해시로 후보 쌍 찾기
    var ncx = Math.max(1, Math.round(Math.sqrt(n)));
    var bAll = { minX: Infinity, minY: Infinity, maxX: -Infinity, maxY: -Infinity };
    segs.forEach(function (s) { bAll.minX = Math.min(bAll.minX, s.x1, s.x2); bAll.maxX = Math.max(bAll.maxX, s.x1, s.x2); bAll.minY = Math.min(bAll.minY, s.y1, s.y2); bAll.maxY = Math.max(bAll.maxY, s.y1, s.y2); });
    var cw = (bAll.maxX - bAll.minX) / ncx || 1, ch = (bAll.maxY - bAll.minY) / ncx || 1;
    var buckets = new Map();
    var fullCheck = [];
    var fullCheckIdx = new Set();
    function clampC(v) { return v < 0 ? 0 : (v >= ncx ? ncx - 1 : v); }
    function addB(ix, iy, si) {
      ix = clampC(ix); iy = clampC(iy);
      var k = ix * ncx + iy; if (!buckets.has(k)) buckets.set(k, []); buckets.get(k).push(si);
    }
    for (var bi = 0; bi < n; bi++) {
      var s = segs[bi];
      var x0 = Math.floor((Math.min(s.x1, s.x2) - e2 - bAll.minX) / cw), x1b = Math.floor((Math.max(s.x1, s.x2) + e2 - bAll.minX) / cw);
      var y0 = Math.floor((Math.min(s.y1, s.y2) - e2 - bAll.minY) / ch), y1b = Math.floor((Math.max(s.y1, s.y2) + e2 - bAll.minY) / ch);
      x0 = clampC(x0); x1b = clampC(x1b); y0 = clampC(y0); y1b = clampC(y1b);
      if ((x1b - x0 + 1) * (y1b - y0 + 1) > 6000) { fullCheckIdx.add(bi); continue; } // 아주 긴 선분은 아래 전수 검사
      for (var gx2 = x0; gx2 <= x1b; gx2++) for (var gy2 = y0; gy2 <= y1b; gy2++) addB(gx2, gy2, bi);
    }
    var checked = new Set();
    // (전수 검사 목록은 위에서 선언)
    function processPair(a1, b1) {
      if (a1 === b1) return;
      if (a1 > b1) { var tt = a1; a1 = b1; b1 = tt; }
      var pk = a1 * n + b1; if (checked.has(pk)) return; checked.add(pk);
      var A = segs[a1], B = segs[b1];
      // 빠른 bbox 컷
      if (Math.max(A.x1, A.x2) < Math.min(B.x1, B.x2) - e2 || Math.max(B.x1, B.x2) < Math.min(A.x1, A.x2) - e2) return;
      if (Math.max(A.y1, A.y2) < Math.min(B.y1, B.y2) - e2 || Math.max(B.y1, B.y2) < Math.min(A.y1, A.y2) - e2) return;
      var r1x = A.x2 - A.x1, r1y = A.y2 - A.y1, r2x = B.x2 - B.x1, r2y = B.y2 - B.y1;
      var den = r1x * r2y - r1y * r2x;
      var len1 = Math.hypot(r1x, r1y), len2 = Math.hypot(r2x, r2y);
      if (Math.abs(den) > 1e-12 * len1 * len2) {
        var t = ((B.x1 - A.x1) * r2y - (B.y1 - A.y1) * r2x) / den;
        var u = ((B.x1 - A.x1) * r1y - (B.y1 - A.y1) * r1x) / den;
        var tolT1 = e2 / (len1 || 1), tolT2 = e2 / (len2 || 1);
        if (t >= -tolT1 && t <= 1 + tolT1 && u >= -tolT2 && u <= 1 + tolT2) {
          var px = A.x1 + r1x * t, py = A.y1 + r1y * t;
          if (t > tolT1 && t < 1 - tolT1) splits[a1].push([px, py]);
          if (u > tolT2 && u < 1 - tolT2) splits[b1].push([px, py]);
        }
      } else {
        // 평행: 한 선분의 끝점이 다른 선분 위에 있는지
        function endsOn(P, Q, si) {
          var c1 = distPointSegment(P.x1, P.y1, Q.x1, Q.y1, Q.x2, Q.y2);
          if (c1.d < e2 && c1.t > 1e-6 && c1.t < 1 - 1e-6) splits[si].push([c1.x, c1.y]);
          var c2 = distPointSegment(P.x2, P.y2, Q.x1, Q.y1, Q.x2, Q.y2);
          if (c2.d < e2 && c2.t > 1e-6 && c2.t < 1 - 1e-6) splits[si].push([c2.x, c2.y]);
        }
        endsOn(B, A, a1); endsOn(A, B, b1);
      }
    }
    for (var bj = 0; bj < n; bj++) {
      var s2 = segs[bj];
      var bx0 = Math.floor((Math.min(s2.x1, s2.x2) - e2 - bAll.minX) / cw), bx1 = Math.floor((Math.max(s2.x1, s2.x2) + e2 - bAll.minX) / cw);
      var by0 = Math.floor((Math.min(s2.y1, s2.y2) - e2 - bAll.minY) / ch), by1 = Math.floor((Math.max(s2.y1, s2.y2) + e2 - bAll.minY) / ch);
      bx0 = clampC(bx0); bx1 = clampC(bx1); by0 = clampC(by0); by1 = clampC(by1);
      if (fullCheckIdx.has(bj)) { fullCheck.push(bj); continue; }
      for (var gx3 = bx0; gx3 <= bx1; gx3++) for (var gy3 = by0; gy3 <= by1; gy3++) {
        var arr2 = buckets.get(gx3 * ncx + gy3);
        if (arr2) for (var q2 = 0; q2 < arr2.length; q2++) processPair(bj, arr2[q2]);
      }
    }
    for (var fc = 0; fc < fullCheck.length; fc++) for (var fj = 0; fj < n; fj++) processPair(fullCheck[fc], fj);

    // 4) 분할 후 간선 생성·중복 병합 (양자화 키)
    var q = 1e3; // 0.001mm
    var vertMap = new Map(); var verts = [];
    function vid(x, y) {
      var k = Math.round(x * q) + ',' + Math.round(y * q);
      var id = vertMap.get(k);
      if (id === undefined) { id = verts.length; verts.push([x, y]); vertMap.set(k, id); }
      return id;
    }
    var edgeSet = new Map(); var edges = [];
    function addEdge(u, v) {
      if (u === v) return;
      var k = u < v ? u + '_' + v : v + '_' + u;
      if (edgeSet.has(k)) return;
      edgeSet.set(k, edges.length); edges.push([u, v]);
    }
    for (var si2 = 0; si2 < n; si2++) {
      var sg2 = segs[si2];
      var L = Math.hypot(sg2.x2 - sg2.x1, sg2.y2 - sg2.y1);
      var sp = splits[si2].map(function (p) {
        var tt2 = ((p[0] - sg2.x1) * (sg2.x2 - sg2.x1) + (p[1] - sg2.y1) * (sg2.y2 - sg2.y1)) / (L * L);
        return { t: tt2, x: sg2.x1 + (sg2.x2 - sg2.x1) * tt2, y: sg2.y1 + (sg2.y2 - sg2.y1) * tt2 };
      }).filter(function (p) { return p.t > 1e-7 && p.t < 1 - 1e-7; });
      sp.sort(function (p, q2) { return p.t - q2.t; });
      var chain = [[sg2.x1, sg2.y1]];
      for (var k2 = 0; k2 < sp.length; k2++) {
        var cur = sp[k2];
        if (k2 > 0) {
          var lastSp = sp[k2 - 1];
          // 같은 교차점 중복 제거
          if (Math.hypot(cur.x - lastSp.x, cur.y - lastSp.y) < 1e-6) continue;
        }
        chain.push([cur.x, cur.y]);
      }
      chain.push([sg2.x2, sg2.y2]);
      for (var k3 = 0; k3 < chain.length - 1; k3++) {
        var A2 = chain[k3], B2 = chain[k3 + 1];
        if (Math.hypot(B2[0] - A2[0], B2[1] - A2[1]) < 1e-6) continue;
        addEdge(vid(A2[0], A2[1]), vid(B2[0], B2[1]));
      }
    }

    // 5) 절반 간선 + 꼭짓점별 각도 정렬
    var adj = verts.map(function () { return []; });
    var half = []; // {from,to,twin,angle}
    edges.forEach(function (e, ei) {
      var h1 = half.length; half.push({ from: e[0], to: e[1], twin: h1 + 1, edge: ei });
      var h2 = half.length; half.push({ from: e[1], to: e[0], twin: h1, edge: ei });
      adj[e[0]].push(h1); adj[e[1]].push(h2);
    });
    var posInAdj = new Array(half.length).fill(-1);
    adj.forEach(function (list) {
      list.forEach(function (h) {
        var a = half[h]; var p0 = verts[a.from], p1 = verts[a.to];
        a.angle = Math.atan2(p1[1] - p0[1], p1[0] - p0[0]);
      });
      list.sort(function (x, y) { return half[x].angle - half[y].angle; });
      list.forEach(function (h, idx) { posInAdj[h] = idx; });
    });

    // 6) 얼굴 순회: h(u→v)의 다음 = v에서 twin(h)의 시계방향 이전 간선
    var visited = new Array(half.length).fill(false);
    var faces = [];
    for (var h0 = 0; h0 < half.length; h0++) {
      if (visited[h0]) continue;
      var cyc = [];
      var curH = h0, guard = 0;
      while (curH !== -1 && !visited[curH] && guard++ < half.length + 5) {
        visited[curH] = true;
        cyc.push(half[curH].from);
        var tw = half[curH].twin;
        var listV = adj[half[curH].to];
        var pos = posInAdj[tw];
        var nextH = listV[(pos - 1 + listV.length) % listV.length];
        curH = nextH;
      }
      if (curH !== h0) continue;
      if (cyc.length < 3) continue;
      var poly = cyc.map(function (vi) { return [verts[vi][0], verts[vi][1]]; });
      var area = polygonArea(poly);
      if (area > 1e-4) { // CCW = 유한(내부) 얼굴
        faces.push({ vertices: poly, area: area, perimeter: polygonPerimeter(poly, true), bbox: bboxOf(poly) });
      }
    }
    faces.sort(function (x, y) { return x.area - y.area; });

    var t1 = (typeof performance !== 'undefined' && performance.now) ? performance.now() : Date.now();
    return {
      vertices: verts, edges: edges, half: half, faces: faces,
      stats: { inputSegments: raw.length, segments: segs.length, vertices: verts.length, edges: edges.length, faces: faces.length, tolerance: tol, ms: Math.round(t1 - t0) }
    };
  }

  /** 평면 그래프에서 점을 둘러싼 가장 작은 얼굴 */
  function findFaceAt(graph, x, y) {
    if (!graph || !graph.faces) return null;
    for (var i = 0; i < graph.faces.length; i++) {
      var f = graph.faces[i], b = f.bbox;
      if (b && (x < b.minX || x > b.maxX || y < b.minY || y > b.maxY)) continue;
      if (pointInPolygon(x, y, f.vertices) || pointNearPolygonEdge(x, y, f.vertices, 1e-3)) return f;
    }
    return null;
  }

  // ───────────────────────────── 스냅 후보 ─────────────────────────────

  /** 꼭짓점/끝점 스냅 후보: 보이는 엔티티의 선분 끝점·원 중심·폴리라인 꼭짓점 */
  function getSnapPoints(doc, hidden) {
    var out = [];
    var ents = doc.entities || [];
    function add(x, y, kind) { out.push({ x: x, y: y, kind: kind || '끝점' }); }
    for (var i = 0; i < ents.length; i++) {
      var e = ents[i];
      if (hidden && hidden[e.layer]) continue;
      if (e.type === 'line') { add(e.x1, e.y1); add(e.x2, e.y2); }
      else if (e.type === 'polyline') { (e.flat || []).forEach(function (p) { add(p[0], p[1]); }); }
      else if (e.type === 'arc') { (e.flat || []).forEach(function (p, idx, arr) { if (idx === 0 || idx === arr.length - 1) add(p[0], p[1]); }); }
      else if (e.type === 'circle') { add(e.cx, e.cy, '중심'); add(e.cx + e.r, e.cy); add(e.cx - e.r, e.cy); add(e.cx, e.cy + e.r); add(e.cx, e.cy - e.r); }
      else if (e.type === 'path') { (e.flat || []).forEach(function (p) { add(p[0], p[1]); }); }
      else if (e.type === 'hatch') { (e.loops || []).forEach(function (lp) { lp.forEach(function (p) { add(p[0], p[1]); }); }); }
    }
    return out;
  }

  /** 화면 반경 안의 가장 가까운 스냅 점 (끝점 우선) */
  function snapToPoints(points, x, y, radius, scale) {
    var rWorld = radius / scale;
    var best = null, bestD = rWorld;
    for (var i = 0; i < points.length; i++) {
      var p = points[i];
      var d = Math.hypot(p.x - x, p.y - y);
      if (d <= bestD) { bestD = d; best = p; }
    }
    if (best) return { x: best.x, y: best.y, kind: best.kind, snapped: true };
    return { x: x, y: y, kind: '', snapped: false };
  }

  /** 선분 근처의 교차점 스냅: 커서 근처 선분 두 개의 교점 */
  function snapToIntersections(segments, x, y, radiusPx, scale) {
    var rWorld = radiusPx / scale;
    var near = [];
    for (var i = 0; i < segments.length; i++) {
      var s = segments[i];
      var d = distPointSegment(x, y, s.x1, s.y1, s.x2, s.y2).d;
      if (d <= rWorld * 2.5) near.push(s);
    }
    var best = null, bestD = rWorld;
    for (var a = 0; a < near.length; a++) for (var b = a + 1; b < near.length; b++) {
      var A = near[a], B = near[b];
      var r1x = A.x2 - A.x1, r1y = A.y2 - A.y1, r2x = B.x2 - B.x1, r2y = B.y2 - B.y1;
      var den = r1x * r2y - r1y * r2x;
      if (Math.abs(den) < 1e-12) continue;
      var t = ((B.x1 - A.x1) * r2y - (B.y1 - A.y1) * r2x) / den;
      var u = ((B.x1 - A.x1) * r1y - (B.y1 - A.y1) * r1x) / den;
      if (t < -1e-6 || t > 1 + 1e-6 || u < -1e-6 || u > 1 + 1e-6) continue;
      var px = A.x1 + r1x * t, py = A.y1 + r1y * t;
      var dd = Math.hypot(px - x, py - y);
      if (dd <= bestD) { bestD = dd; best = { x: px, y: py }; }
    }
    return best ? { x: best.x, y: best.y, kind: '교차점', snapped: true } : null;
  }

  // ───────────────────────────── 내보내기용 표 데이터 ─────────────────────────────

  function round(n, d) { var f = Math.pow(10, d == null ? 3 : d); return Math.round(n * f) / f; }

  /** 상세 시트 행 (헤더 포함) */
  function buildDetailRows(items, panesById) {
    var rows = [['No', '위치명', '종류', '자재', '부호', '도면', '원면적(㎡)', '경사 보정', '경사 보정 면적(㎡)', '수량', '적용 면적(㎡)', '길이(m)', '폭(mm)', '할증(%)', '최종 물량(㎡)', '최종 길이(m)', '둘레(m)', '비고', '원본']];
    (items || []).forEach(function (it, idx) {
      var c = computeItem(it);
      var pane = panesById && panesById[it.paneId];
      var src = it.source || {};
      var origin = [src.modeLabel || src.mode || '', src.entityType || '', src.layer ? '레이어 ' + src.layer : ''].filter(Boolean).join(' · ');
      var isLinear = c.kind === 'linear';
      rows.push([
        idx + 1,
        it.location || '',
        isLinear ? (c.useArea ? '전개면적' : '길이') : '면적',
        c.materialName,
        c.sign > 0 ? '추가' : '공제',
        pane && pane.label ? pane.label : (it.paneLabel || ''),
        isLinear ? (c.useArea ? round(c.developedArea, 4) : '') : round(c.baseArea, 4),
        isLinear ? (c.useArea ? '전개폭 ' + c.widthMm + 'mm' : '길이 전용') : c.slopeLabel,
        isLinear ? (c.useArea ? round(c.developedArea, 4) : '') : round(c.slopedArea, 4),
        c.count,
        (isLinear && !c.useArea) ? '' : round(c.appliedArea, 4),
        isLinear ? round(c.lengthM, 4) : '',
        isLinear && c.useArea ? c.widthMm : '',
        c.markup,
        (isLinear && !c.useArea) ? '' : round(c.finalQty, 4),
        isLinear ? round(c.lengthFinal, 4) : '',
        isLinear ? '' : round(c.perimeter, 3),
        it.note || '',
        origin
      ]);
    });
    return rows;
  }

  /** 요약 시트 행 (헤더 포함) */
  function buildSummaryRows(items, meta) {
    var sum = computeSummary(items);
    var m = meta || {};
    var rows = [];
    rows.push(['CAD 도면 면적 산출 내역서']);
    rows.push(['작성일시', m.savedAt || '', '단위', m.unit || 'mm']);
    rows.push([]);
    rows.push(['자재별 집계']);
    rows.push(['자재', '추가 면적(㎡)', '공제 면적(㎡)', '순면적(㎡)', '할증 반영 최종(㎡)', '길이 합계(m)']);
    sum.materialRows.forEach(function (r) {
      rows.push([r.key, round(r.add, 3), round(r.deduct, 3), round(r.net, 3), round(r.finalQty, 3), round(r.lengthNet, 3)]);
    });
    rows.push(['합계', round(sum.addTotal, 3), round(sum.deductTotal, 3), round(sum.netTotal, 3), round(sum.finalTotal, 3), round(sum.lengthNet, 3)]);
    rows.push([]);
    rows.push(['위치별 집계']);
    rows.push(['위치명', '추가(㎡)', '공제(㎡)', '순면적(㎡)', '할증 반영 최종(㎡)', '길이 합계(m)', '구역 수']);
    sum.locationRows.forEach(function (r) {
      rows.push([r.key, round(r.add, 3), round(r.deduct, 3), round(r.net, 3), round(r.finalQty, 3), round(r.lengthNet, 3), r.count]);
    });
    rows.push([]);
    rows.push(['도면 정보']);
    rows.push(['창', '라벨', '파일', '엔티티 수']);
    (m.panes || []).forEach(function (p) {
      rows.push([p.index, p.label || '', p.fileName || '', p.entityCount == null ? '' : p.entityCount]);
    });
    rows.push([]);
    rows.push(['합계 요약']);
    rows.push(['추가 합계(㎡)', round(sum.addTotal, 3)]);
    rows.push(['공제 합계(㎡)', round(sum.deductTotal, 3)]);
    rows.push(['순면적(㎡)', round(sum.netTotal, 3)]);
    rows.push(['할증 반영 최종 물량(㎡)', round(sum.finalTotal, 3)]);
    rows.push(['길이 합계(m) — 추가', round(sum.lengthAdd, 3)]);
    rows.push(['길이 합계(m) — 공제', round(sum.lengthDeduct, 3)]);
    rows.push(['길이 합계(m) — 순', round(sum.lengthNet, 3)]);
    rows.push(['길이 합계(m) — 할증 반영 최종', round(sum.lengthFinal, 3)]);
    return rows;
  }

  function csvEscape(v) {
    var s = v == null ? '' : String(v);
    if (/[",\n]/.test(s)) return '"' + s.replace(/"/g, '""') + '"';
    return s;
  }

  function buildCsv(items, panesById) {
    var rows = buildDetailRows(items, panesById);
    return '\uFEFF' + rows.map(function (r) { return r.map(csvEscape).join(','); }).join('\r\n') + '\r\n';
  }

  // ───────────────────────────── 직렬화 ─────────────────────────────

  function exportProject(state) {
    return {
      format: 'cad-area-project', version: VERSION, savedAt: new Date().toISOString(),
      unit: state.unit || 'mm',
      panes: state.panes.map(function (p) { return { id: p.id, label: p.label, docId: p.docId || null, hidden: Array.from(p.hidden || []) }; }),
      docs: Object.keys(state.docs).map(function (id) { var d = state.docs[id]; return { id: id, name: d.name, text: d.text }; }),
      items: state.items
    };
  }

  function validateProject(obj) {
    if (!obj || typeof obj !== 'object') return { ok: false, error: 'JSON 파일을 읽을 수 없습니다.' };
    if (obj.format !== 'cad-area-project') return { ok: false, error: 'CAD 도면 면적 산출기 프로젝트 JSON이 아닙니다.' };
    if (!Array.isArray(obj.items)) return { ok: false, error: '항목(items)이 없습니다.' };
    return { ok: true };
  }

  return {
    VERSION: VERSION, MATERIALS: MATERIALS, UNIT_FACTORS: UNIT_FACTORS,
    // 기하
    dist: dist, polygonArea: polygonArea, polygonPerimeter: polygonPerimeter, pointInPolygon: pointInPolygon,
    pointNearPolygonEdge: pointNearPolygonEdge, distPointSegment: distPointSegment, polygonCentroid: polygonCentroid,
    ensureCCW: ensureCCW, flattenPolyline: flattenPolyline, bulgeArcPoints: bulgeArcPoints,
    circlePolygon: circlePolygon, arcPoints: arcPoints, bboxOf: bboxOf,
    // 파서
    tokenizeDxf: tokenizeDxf, parseDxf: parseDxf, cleanMText: cleanMText, decodeDxfBuffer: decodeDxfBuffer,
    // 계산
    unitFactor: unitFactor, mm2ToM2: mm2ToM2, mmToM: mmToM, slopeInfo: slopeInfo, computeItem: computeItem,
    computeSummary: computeSummary, itemMaterial: itemMaterial, round: round,
    polylineLengthMm: polylineLengthMm, flatLengthMm: flatLengthMm, entityLengthMm: entityLengthMm, computeLinearItem: computeLinearItem,
    getLinearCandidates: getLinearCandidates, distPointCandidate: distPointCandidate, findLinearCandidate: findLinearCandidate,
    // 선택·추적
    getPickCandidates: getPickCandidates, candidateContains: candidateContains, findPickCandidate: findPickCandidate,
    hatchLoopsToShapes: hatchLoopsToShapes, collectSegments: collectSegments, buildPlanarGraph: buildPlanarGraph,
    findFaceAt: findFaceAt, getSnapPoints: getSnapPoints, snapToPoints: snapToPoints, snapToIntersections: snapToIntersections,
    // 표·직렬화
    buildDetailRows: buildDetailRows, buildSummaryRows: buildSummaryRows, buildCsv: buildCsv,
    exportProject: exportProject, validateProject: validateProject
  };
});
