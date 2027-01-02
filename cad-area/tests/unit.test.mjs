// CAD 도면 면적 산출기 (cad-area) v1.0.0 — Node 단위 테스트
// 실행: node --test tests/unit.test.mjs   (Node 18+)
import test from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const C = require('../cad-core.js');
const S = require('../sample-dxf.js');

const near = (a, b, eps = 1e-6) => assert.ok(Math.abs(a - b) <= eps, `expected ${a} ≈ ${b} (±${eps})`);

// ───────────── 1. 기하 기초 ─────────────
test('shoelace 면적·둘레: 3,000×2,000 사각형', () => {
  const sq = [[0, 0], [3000, 0], [3000, 2000], [0, 2000]];
  assert.equal(Math.abs(C.polygonArea(sq)), 6e6);
  assert.equal(C.polygonPerimeter(sq, true), 10000);
  near(C.mm2ToM2(Math.abs(C.polygonArea(sq))), 6);
  near(C.mmToM(sq.length ? C.polygonPerimeter(sq, true) : 0), 10);
});

test('shoelace: CW로 뒤집어도 절댓값 동일, ensureCCW', () => {
  const cw = [[0, 0], [0, 2000], [3000, 2000], [3000, 0]];
  assert.equal(C.polygonArea(cw), -6e6);
  const ccw = C.ensureCCW(cw);
  assert.equal(C.polygonArea(ccw), 6e6);
});

test('단위 환산: mm/cm/m 계수', () => {
  assert.equal(C.unitFactor('mm'), 1);
  assert.equal(C.unitFactor('cm'), 10);
  assert.equal(C.unitFactor('m'), 1000);
  near(C.mm2ToM2(1e6), 1);
  near(C.mmToM(1234), 1.234);
});

test('bulge 호: 직선 반원(bulge=1) 호 길이 = πr, 평탄화 점이 호 위에 있음', () => {
  // p1=(0,0) → p2=(2000,0), bulge=1 → 반지름 1000 반원, 길이 π·1000
  const len = C.polylineLengthMm([{ x: 0, y: 0, bulge: 1 }, { x: 2000, y: 0, bulge: 0 }], false);
  near(len, Math.PI * 1000, 1e-6);
  const pts = C.bulgeArcPoints(0, 0, 2000, 0, 1, Math.PI / 36);
  assert.ok(pts.length >= 20);
  for (const p of pts) near(Math.hypot(p[0] - 1000, p[1]), 1000, 1e-6);
  // bulge=tan(90°/4) → 90° 호: 현 2000 → r = 2000/(2 sin45°) = 1414.21, 길이 = r·π/2 = 2221.44
  const l90 = C.polylineLengthMm([{ x: 0, y: 0, bulge: Math.tan(Math.PI / 8) }, { x: 2000, y: 0, bulge: 0 }], false);
  near(l90, Math.PI / 2 * (2000 / (2 * Math.sin(Math.PI / 4))), 1e-6);
});

test('bulge 음수(시계 방향) 호: 길이 동일, 반대쪽으로 휨', () => {
  const l = C.polylineLengthMm([{ x: 0, y: 0, bulge: -1 }, { x: 2000, y: 0, bulge: 0 }], false);
  near(l, Math.PI * 1000, 1e-6);
  const pts = C.bulgeArcPoints(0, 0, 2000, 0, -1, Math.PI / 36);
  const mid = pts[Math.floor(pts.length / 2)];
  assert.ok(mid[1] > 0, '음수 bulge 반원은 +y 쪽으로 휜다');
});

test('원호 ARC 길이: r=1400, 80°→140° = 60° → r·π/3', () => {
  const e = { type: 'arc', cx: 0, cy: 0, r: 1400, a0: 80, a1: 140 };
  near(C.entityLengthMm(e), 1400 * Math.PI / 3, 1e-6);
});

// ───────────── 2. DXF 파서 ─────────────
function mkDxf(entities) {
  return ['0', 'SECTION', '2', 'ENTITIES', ...entities, '0', 'ENDSEC', '0', 'EOF', ''].join('\n');
}

test('DXF: LINE · CIRCLE · ARC · TEXT 파싱', () => {
  const doc = C.parseDxf(mkDxf([
    '0', 'LINE', '8', 'W', '10', '0', '20', '0', '11', '1000', '21', '0',
    '0', 'CIRCLE', '8', 'W', '10', '500', '20', '500', '40', '100',
    '0', 'ARC', '8', 'W', '10', '0', '20', '0', '40', '200', '50', '0', '51', '90',
    '0', 'TEXT', '8', 'T', '10', '10', '20', '20', '40', '100', '1', '평면도'
  ]));
  assert.equal(doc.entities.length, 4);
  const [l, c, a, t] = doc.entities;
  assert.equal(l.type, 'line'); assert.equal(C.entityLengthMm(l), 1000);
  assert.equal(c.type, 'circle'); assert.equal(c.r, 100); near(C.entityLengthMm(c), 2 * Math.PI * 100);
  assert.equal(a.type, 'arc'); near(C.entityLengthMm(a), 200 * Math.PI / 2);
  assert.equal(t.type, 'text'); assert.equal(t.text, '평면도'); assert.equal(t.height, 100);
});

test('DXF: LWPOLYLINE 닫힘·bulge·열림 파싱', () => {
  const doc = C.parseDxf(mkDxf([
    '0', 'LWPOLYLINE', '8', 'W', '90', '4', '70', '1',
    '10', '0', '20', '0', '10', '1000', '20', '0', '42', '0.5', '10', '1000', '20', '1000', '10', '0', '20', '1000',
    '0', 'LWPOLYLINE', '8', 'W', '90', '2', '70', '0', '10', '0', '20', '0', '10', '500', '20', '0'
  ]));
  const [p1, p2] = doc.entities;
  assert.equal(p1.closed, true);
  assert.equal(p1.points.length, 4);
  assert.equal(p1.points[1].bulge, 0.5);
  assert.equal(p2.closed, false);
  // bulge 호는 평탄화 점 수가 늘어난다
  assert.ok(p1.flat.length > 4);
});

test('DXF: POLYLINE/VERTEX/SEQEND (구형 폴리라인)', () => {
  const doc = C.parseDxf(mkDxf([
    '0', 'POLYLINE', '8', 'W', '70', '1',
    '0', 'VERTEX', '8', 'W', '10', '0', '20', '0',
    '0', 'VERTEX', '8', 'W', '10', '4000', '20', '0',
    '0', 'VERTEX', '8', 'W', '10', '4000', '20', '2000',
    '0', 'VERTEX', '8', 'W', '10', '0', '20', '2000',
    '0', 'SEQEND', '8', 'W'
  ]));
  assert.equal(doc.entities.length, 1);
  const p = doc.entities[0];
  assert.equal(p.closed, true);
  near(Math.abs(C.polygonArea(p.flat)) / 1e6, 8);
});

test('DXF: HATCH 폴리라인 경로(닫힘) 파싱', () => {
  const doc = C.parseDxf(mkDxf([
    '0', 'HATCH', '8', 'H', '2', 'SOLID', '70', '1', '71', '0', '91', '1',
    '92', '2', '72', '0', '73', '1', '93', '4',
    '10', '0', '20', '0', '10', '3000', '20', '0', '10', '3000', '20', '1500', '10', '0', '20', '1500',
    '97', '0', '75', '0', '76', '1', '98', '0'
  ]));
  const h = doc.entities[0];
  assert.equal(h.type, 'hatch');
  assert.equal(h.loops.length, 1);
  near(Math.abs(C.polygonArea(h.loops[0])) / 1e6, 4.5);
  const cands = C.getPickCandidates(doc, {});
  assert.equal(cands.length, 1);
  near(cands[0].area / 1e6, 4.5);
});

test('DXF: HATCH 엣지 경로(line 4개) 파싱', () => {
  const doc = C.parseDxf(mkDxf([
    '0', 'HATCH', '8', 'H', '2', 'ANSI31', '70', '0', '71', '0', '91', '1',
    '92', '1', '93', '4',
    '72', '1', '10', '0', '20', '0', '11', '2000', '21', '0',
    '72', '1', '10', '2000', '20', '0', '11', '2000', '21', '1000',
    '72', '1', '10', '2000', '20', '1000', '11', '0', '21', '1000',
    '72', '1', '10', '0', '20', '1000', '11', '0', '21', '0',
    '97', '0', '75', '0', '76', '1', '98', '0'
  ]));
  const h = doc.entities[0];
  assert.equal(h.loops.length, 1);
  near(Math.abs(C.polygonArea(h.loops[0])) / 1e6, 2);
});

test('DXF: MTEXT 서식 제거 · 블록 INSERT 전개', () => {
  const dxf = [
    '0', 'SECTION', '2', 'BLOCKS',
    '0', 'BLOCK', '2', 'WIN', '10', '0', '20', '0',
    '0', 'LWPOLYLINE', '8', 'A-WINDOW', '90', '4', '70', '1',
    '10', '0', '20', '0', '10', '1000', '20', '0', '10', '1000', '20', '2000', '10', '0', '20', '2000',
    '0', 'ENDBLK',
    '0', 'ENDSEC',
    '0', 'SECTION', '2', 'ENTITIES',
    '0', 'INSERT', '8', 'A-WIN-REF', '2', 'WIN', '10', '5000', '20', '1000', '41', '2', '42', '2', '50', '0',
    '0', 'MTEXT', '8', 'T', '10', '0', '20', '0', '40', '200', '1', '{\\fArial|b0;외장} \\P\\H2x;판넬 2000×1000',
    '0', 'ENDSEC', '0', 'EOF', ''
  ].join('\n');
  const doc = C.parseDxf(dxf);
  const poly = doc.entities.find(e => e.type === 'polyline');
  assert.ok(poly, 'INSERT가 폴리라인으로 전개돼야 한다');
  assert.equal(poly.layer, 'A-WIN-REF');
  near(Math.abs(C.polygonArea(poly.flat)) / 1e6, 4 * 2); // 1,000×2,000 × 배율2×2 = 8㎡
  const bb = C.bboxOf(poly.flat);
  assert.equal(bb.minX, 5000); assert.equal(bb.maxY, 5000);
  const txt = doc.entities.find(e => e.type === 'text');
  assert.ok(txt.text.includes('외장'));
  assert.ok(txt.text.includes('판넬 2000×1000'));
  assert.ok(!txt.text.includes('\\f'));
});

test('DXF: DWG·비-DXF 파일은 엔티티 0 + 안내 가능', () => {
  const doc = C.parseDxf('AC1027 가짜 DWG 바이너리');
  assert.equal(doc.entities.length, 0);
});

// ───────────── 3. 경사·공제·배수·할증 ─────────────
test('경사 보정: 경사각 20° → 1/cos20°, 기울기 비 10:3 → atan(3/10)', () => {
  const a = C.slopeInfo({ mode: 'angle', angle: 20 });
  assert.ok(a.valid);
  near(a.factor, 1 / Math.cos(20 * Math.PI / 180), 1e-9);
  near(a.deg, 20);
  const r = C.slopeInfo({ mode: 'ratio', ratioRun: 10, ratioRise: 3 });
  assert.ok(r.valid);
  near(r.deg, Math.atan2(3, 10) * 180 / Math.PI, 1e-9);
  near(r.factor, Math.sqrt(109) / 10, 1e-9);
  assert.equal(C.slopeInfo({ mode: 'none' }).factor, 1);
  assert.equal(C.slopeInfo({ mode: 'angle', angle: 90 }).valid, false);
  assert.equal(C.slopeInfo({ mode: 'ratio', ratioRun: 0, ratioRise: 3 }).valid, false);
});

test('항목 계산: 면적·경사·배수·공제·할증', () => {
  const rect = [[0, 0], [5000, 0], [5000, 4000], [0, 4000]]; // 20㎡
  const wall = { vertices: rect, sign: 1, count: 1, slope: { mode: 'none' }, markup: 0 };
  let c = C.computeItem(wall);
  near(c.baseArea, 20); near(c.slopedArea, 20); near(c.finalQty, 20); near(c.perimeter, 18);

  const roof = { vertices: rect, sign: 1, count: 2, slope: { mode: 'angle', angle: 20 }, markup: 10 };
  c = C.computeItem(roof);
  near(c.slopedArea, 20 / Math.cos(20 * Math.PI / 180), 1e-9);
  near(c.appliedArea, 2 * 20 / Math.cos(20 * Math.PI / 180), 1e-9);
  near(c.finalQty, 2 * 20 / Math.cos(20 * Math.PI / 180) * 1.1, 1e-9);
  near(c.perimeterTotal, 36);

  const win = { vertices: [[0, 0], [2000, 0], [2000, 1400], [0, 1400]], sign: -1, count: 3, slope: { mode: 'none' }, markup: 0 };
  c = C.computeItem(win);
  near(c.slopedArea, 2.8); near(c.appliedArea, -8.4); near(c.finalQty, -8.4);
});

test('구멍(holes) 있는 면적: 외곽 20㎡ − 구멍 3㎡ = 17㎡, 둘레 +12m', () => {
  const item = {
    vertices: [[0, 0], [5000, 0], [5000, 4000], [0, 4000]],
    holes: [[[1000, 1000], [1000, 2500], [3000, 2500], [3000, 1000]]], // 2×1.5=3㎡ 둘레 7m
    sign: 1, count: 1, slope: { mode: 'none' }, markup: 0
  };
  const c = C.computeItem(item);
  near(c.baseArea, 17); near(c.perimeter, 25);
});

test('집계: 자재별·위치별 순면적 / 공제 / 할증 최종', () => {
  const items = [
    { location: '남측 입면', material: '징크', vertices: [[0, 0], [10000, 0], [10000, 5000], [0, 5000]], sign: 1, count: 1, slope: { mode: 'none' }, markup: 5 }, // 50
    { location: '남측 입면', material: '징크', vertices: [[0, 0], [2000, 0], [2000, 1400], [0, 1400]], sign: -1, count: 3, slope: { mode: 'none' }, markup: 0 }, // -8.4
    { location: '지붕', material: '알루미늄복합판넬', vertices: [[0, 0], [10000, 0], [10000, 5000], [0, 5000]], sign: 1, count: 1, slope: { mode: 'angle', angle: 60 }, markup: 0 } // 50 / cos60 = 100
  ];
  const s = C.computeSummary(items);
  near(s.addTotal, 150); near(s.deductTotal, 8.4); near(s.netTotal, 141.6);
  // 할증: 징크 50×1.05=52.5 − 8.4 = 44.1 ; ACP 100 → total 144.1
  near(s.finalTotal, 144.1);
  const zinc = s.materialRows.find(r => r.key === '징크');
  near(zinc.add, 50); near(zinc.deduct, 8.4); near(zinc.net, 41.6); near(zinc.finalQty, 44.1);
  const loc = s.locationRows.find(r => r.key === '남측 입면');
  near(loc.net, 41.6); near(loc.finalQty, 44.1);
  assert.equal(s.locationRows.length, 2);
});

// ───────────── 4. ④ 선 길이 / 전개면적 ─────────────
test('④ 선 길이 항목: 길이 전용(m)과 전개면적(㎡) = 길이 × 폭', () => {
  // 곡면 캐노피: 1000mm 반원 호(길이 π m) + 직선 2000mm → 5.1416m
  const lengthMm = C.polylineLengthMm([{ x: 0, y: 0, bulge: 1 }, { x: 2000, y: 0, bulge: 0 }, { x: 4000, y: 0, bulge: 0 }], false);
  near(lengthMm, Math.PI * 1000 + 2000, 1e-6);
  const lengthOnly = C.computeItem({ kind: 'linear', lengthMm, useArea: false, widthMm: 4500, sign: 1, count: 1, markup: 0, material: '캐노피' });
  near(lengthOnly.lengthM, lengthMm / 1000); near(lengthOnly.lengthFinal, lengthMm / 1000);
  assert.equal(lengthOnly.useArea, false); assert.equal(lengthOnly.finalQty, 0); assert.equal(lengthOnly.appliedArea, 0);

  const dev = C.computeItem({ kind: 'linear', lengthMm: 8000, useArea: true, widthMm: 350, sign: 1, count: 2, markup: 10, material: '후레싱' });
  near(dev.lengthM, 8); near(dev.developedArea, 8000 * 350 / 1e6); near(dev.developedArea, 2.8);
  near(dev.appliedArea, 2.8 * 2); near(dev.finalQty, 2.8 * 2 * 1.1);
  near(dev.lengthApplied, 16); near(dev.lengthFinal, 16 * 1.1);
  assert.equal(dev.materialName, '후레싱');
});

test('④ 집계: 길이 합계(m)가 요약·자재별·위치별에 반영, 길이 전용은 면적에 안 들어감', () => {
  const items = [
    { kind: 'linear', location: '처마 후레싱', material: '후레싱', lengthMm: 8000, useArea: true, widthMm: 350, sign: 1, count: 2, markup: 0 }, // 16m, 5.6㎡
    { kind: 'linear', location: '곡면 캐노피', material: '캐노피', vertices: [[0, 0], [3000, 0], [6000, 0]], lengthMm: 6000, useArea: false, widthMm: 0, sign: 1, count: 1, markup: 0 }, // 6m
    { kind: 'linear', location: '곡면 캐노피', material: '캐노피', lengthMm: 1500, useArea: true, widthMm: 4500, sign: 1, count: 1, slope: { mode: 'none' }, markup: 0 }, // 1.5m, 6.75㎡
    { location: '벽체', material: '징크', vertices: [[0, 0], [4000, 0], [4000, 2500], [0, 2500]], sign: 1, count: 1, slope: { mode: 'none' }, markup: 0 } // 10㎡
  ];
  const s = C.computeSummary(items);
  near(s.addTotal, 5.6 + 6.75 + 10); near(s.netTotal, s.addTotal);
  near(s.lengthAdd, 16 + 6 + 1.5); near(s.lengthNet, 23.5); near(s.lengthFinal, 23.5);
  const flash = s.materialRows.find(r => r.key === '후레싱');
  near(flash.add, 5.6); near(flash.lengthNet, 16); near(flash.net, 5.6);
  const canopy = s.materialRows.find(r => r.key === '캐노피');
  near(canopy.add, 6.75); near(canopy.lengthNet, 7.5); near(canopy.net, 6.75);
  const locC = s.locationRows.find(r => r.key === '곡면 캐노피');
  near(locC.lengthNet, 7.5); near(locC.net, 6.75);
  // 후레싱·캐노피가 기본 자재 목록에 있다
  assert.ok(C.MATERIALS.includes('후레싱'));
  assert.ok(C.MATERIALS.includes('캐노피'));
});

// ───────────── 5. ② 내부 점 찍기(평면 그래프) ─────────────
test('평면 그래프: 사각형 + 칸막이 → 두 얼굴 50/50, 점 포함 얼굴 찾기', () => {
  const segs = [
    { x1: 0, y1: 0, x2: 10, y2: 0 }, { x1: 10, y1: 0, x2: 10, y2: 10 },
    { x1: 10, y1: 10, x2: 0, y2: 10 }, { x1: 0, y1: 10, x2: 0, y2: 0 },
    { x1: 5, y1: 0, x2: 5, y2: 10 }
  ];
  const g = C.buildPlanarGraph(segs, {}, 0);
  assert.equal(g.faces.length, 2);
  const f1 = C.findFaceAt(g, 2, 5), f2 = C.findFaceAt(g, 8, 5);
  near(f1.area, 50); near(f2.area, 50);
  assert.equal(C.findFaceAt(g, 20, 20), null);
});

test('평면 그래프: 틈 허용 오차 — 4mm 틈은 tol 0에서 안 닫히고 tol 5에서 닫힌다', () => {
  const segs = [
    { x1: 0, y1: 0, x2: 1000, y2: 0 }, { x1: 1000, y1: 0, x2: 1000, y2: 1000 },
    { x1: 1000, y1: 1000, x2: 600, y2: 1000 }, { x1: 596, y1: 1000, x2: 0, y2: 1000 },
    { x1: 0, y1: 1000, x2: 0, y2: 0 }
  ];
  const g0 = C.buildPlanarGraph(segs, {}, 0);
  assert.equal(g0.faces.length, 0);
  const g5 = C.buildPlanarGraph(segs, {}, 5);
  assert.ok(g5.faces.length >= 1);
  const f = C.findFaceAt(g5, 500, 500);
  assert.ok(f);
  near(f.area / 1e6, 1, 0.002); // 1㎡ (틈 4mm 보정 오차 무시 수준)
});

test('평면 그래프: T자 교차·중복 선분 처리', () => {
  const segs = [
    { x1: 0, y1: 0, x2: 1000, y2: 0 }, { x1: 1000, y1: 0, x2: 1000, y2: 1000 },
    { x1: 1000, y1: 1000, x2: 0, y2: 1000 }, { x1: 0, y1: 1000, x2: 0, y2: 0 },
    { x1: 0, y1: 500, x2: 1000, y2: 500 },
    { x1: 0, y1: 0, x2: 1000, y2: 0 } // 겹치는 중복 선
  ];
  const g = C.buildPlanarGraph(segs, {}, 0);
  assert.equal(g.faces.length, 2);
  near(C.findFaceAt(g, 200, 200).area / 1e6, 0.5);
  near(C.findFaceAt(g, 200, 800).area / 1e6, 0.5);
});

// ───────────── 6. 내장 샘플 DXF 무결성 ─────────────
test('샘플 DXF: 파싱 통계·레이어·단위(mm)', () => {
  const doc = C.parseDxf(S.dxf);
  assert.equal(doc.unitDetected, 'mm');
  assert.equal(doc.insunits, 4);
  const names = doc.layers.map(l => l.name);
  for (const ln of ['A-WALL', 'A-WINDOW', 'A-ROOF', 'A-HATCH', 'A-DECK', 'A-COL', 'A-TEXT', 'A-DIM', 'A-CANOPY', 'A-FLASH']) {
    assert.ok(names.includes(ln), '레이어 ' + ln);
  }
  const t = doc.stats.byType;
  assert.ok(t.line >= 25, 'LINE ' + t.line);
  assert.ok(t.polyline >= 9, 'LWPOLYLINE ' + t.polyline);
  assert.equal(t.hatch, 2);
  assert.equal(t.circle, 1);
  assert.equal(t.arc, 1);
  assert.equal(t.text >= 15, true);
  assert.equal(S.regions.length, 3);
});

test('샘플 DXF ① 클릭 선택: 지붕 117 · 테라스 7.5 · 해치 3.84/4.0 · 기둥 πr² · 창호 2.8×3 · 도어 4.212 · 박공 73.83', () => {
  const doc = C.parseDxf(S.dxf);
  const cands = C.getPickCandidates(doc, {});
  const areas = cands.map(c => +(c.area / 1e6).toFixed(4)).sort((a, b) => a - b);
  const expected = [1.1310, 2.8, 2.8, 2.8, 3.84, 4.0, 4.212, 7.5, 73.8345, 117].sort((a, b) => a - b);
  for (let i = 0; i < expected.length; i++) near(areas[i], expected[i], 2e-3);
  // 클릭 지점으로 후보 찾기: 창호 안 → 2.8㎡, 해치 안 → 3.84㎡
  const win = C.findPickCandidate(cands, 22000, 6300);
  assert.ok(win && win.entityType === 'LWPOLYLINE'); near(win.area / 1e6, 2.8);
  const hatch = C.findPickCandidate(cands, 15000, 6600);
  assert.ok(hatch && hatch.entityType === 'HATCH'); near(hatch.area / 1e6, 3.84);
  // 원형 기둥 중심 클릭
  const col = C.findPickCandidate(cands, 14600, 8600);
  assert.ok(col && col.entityType === 'CIRCLE'); near(col.area / 1e6, Math.PI * 0.36, 1e-3);
  // 레이어 숨김 시 후보에서 빠진다
  const hidden = { 'A-WINDOW': true };
  const cands2 = C.getPickCandidates(doc, hidden);
  assert.equal(cands2.filter(c => c.layer === 'A-WINDOW').length, 0);
});

test('샘플 DXF ② 내부 점 찍기: 평면 15/25/56 · 정면 벽체 126 · 단면 방 56', () => {
  const doc = C.parseDxf(S.dxf);
  const g = C.buildPlanarGraph(doc, {}, 5);
  assert.ok(g.faces.length >= 10);
  near(C.findFaceAt(g, 2500, 3500).area / 1e6, 15, 1e-3);
  near(C.findFaceAt(g, 2500, 7500).area / 1e6, 25, 1e-3);
  near(C.findFaceAt(g, 8500, 6000).area / 1e6, 56, 1e-3);
  near(C.findFaceAt(g, 27000, 8500).area / 1e6, 126, 1e-3);
  near(C.findFaceAt(g, 46000, 3500).area / 1e6, 56, 1e-3);
  // 해치(닫힌 영역) 안쪽 점도 추적 가능
  near(C.findFaceAt(g, 15000, 6600).area / 1e6, 3.84, 1e-3);
  // 바깥 빈 곳 → null
  assert.equal(C.findFaceAt(g, 99999, 99999), null);
  // 치수선 레이어를 숨겨도 벽체 얼굴은 그대로
  const g2 = C.buildPlanarGraph(doc, { 'A-DIM': true }, 5);
  near(C.findFaceAt(g2, 2500, 3500).area / 1e6, 15, 1e-3);
});

test('샘플 DXF ④ 선 길이: 곡면 캐노피(bulge 호 정확) · ARC 리브 · 후레싱 꺾임선', () => {
  const doc = C.parseDxf(S.dxf);
  const cands = C.getLinearCandidates(doc, {});
  const canopy = cands.filter(c => c.layer === 'A-CANOPY');
  assert.equal(canopy.length, 2);
  const bulgeLine = canopy.find(c => c.entityType === 'LWPOLYLINE');
  const arcRib = canopy.find(c => c.entityType === 'ARC');
  const flash = cands.find(c => c.layer === 'A-FLASH');
  assert.ok(bulgeLine && arcRib && flash);

  // bulge 호 정확 길이: 벽체(S,5350)에서 (S−3500,4700)까지 chord = hypot(3500,650), bulge -0.42
  const chord = Math.hypot(3500, 650);
  const alpha = 4 * Math.atan(0.42);
  const r = chord / (2 * Math.sin(alpha / 2));
  near(bulgeLine.lengthMm, r * alpha, 0.5);
  assert.ok(bulgeLine.lengthMm > chord, '호 길이는 현 길이보다 길다');
  assert.ok(bulgeLine.lengthMm > 3800 && bulgeLine.lengthMm < 4100, 'bulgeLine ' + bulgeLine.lengthMm);

  near(arcRib.lengthMm, 1400 * (60 * Math.PI / 180), 1e-6); // 1466.1mm
  assert.equal(arcRib.exact, true);
  near(arcRib.lengthMm, 1466.077, 1e-2);

  // 후레싱: 경사 구간(hypot(6990, 2550)) + 수직 490mm
  const expectedFlash = Math.hypot(6990, 2550) + 490;
  near(flash.lengthMm, expectedFlash, 0.5);
  assert.ok(flash.lengthMm > 7900 && flash.lengthMm < 8000, 'flash ' + flash.lengthMm);

  // 커서 근처 후보 찾기: 캐노피 호 중간점 근처
  const mid = bulgeLine.flat[Math.floor(bulgeLine.flat.length / 2)];
  const hit = C.findLinearCandidate(cands, mid[0] + 10, mid[1] + 10, 12, 1);
  assert.ok(hit && hit.key === bulgeLine.key);
});

test('샘플 DXF: 스냅 후보(끝점)와 교차점 스냅', () => {
  const doc = C.parseDxf(S.dxf);
  const snaps = C.getSnapPoints(doc, {});
  assert.ok(snaps.length > 80);
  const s = C.snapToPoints(snaps, 44000.5, 2002, 10, 1); // (44000,2000) 코너에서 2.06mm 거리
  assert.equal(s.snapped, true); assert.equal(s.x, 44000); assert.equal(s.y, 2000);
  const segs = [{ x1: 0, y1: 0, x2: 100, y2: 0 }, { x1: 50, y1: -50, x2: 50, y2: 50 }];
  const ix = C.snapToIntersections(segs, 51, 1, 8, 1);
  assert.ok(ix); near(ix.x, 50); near(ix.y, 0);
});

// ───────────── 7. 표·직렬화 ─────────────
test('엑셀 시트 행: 요약(자재별·길이 합계)·상세(전개면적·길이 열) 헤더와 값', () => {
  const items = [
    { location: '정면 벽체', material: '징크', paneId: 'p2', vertices: [[20000, 2000], [34000, 2000], [34000, 11000], [20000, 11000]], sign: 1, count: 1, slope: { mode: 'none' }, markup: 5, source: { modeLabel: '내부 점', layer: 'A-WALL', entityType: 'FACE' } },
    { location: '창호', material: '징크', paneId: 'p2', vertices: [[21000, 5600], [23000, 5600], [23000, 7000], [21000, 7000]], sign: -1, count: 3, slope: { mode: 'none' }, markup: 0, source: { modeLabel: '클릭 선택', layer: 'A-WINDOW', entityType: 'LWPOLYLINE' } },
    { kind: 'linear', location: '처마 후레싱', material: '후레싱', paneId: 'p3', lengthMm: 8000, useArea: true, widthMm: 350, sign: 1, count: 1, markup: 0, source: { modeLabel: '선 길이', layer: 'A-FLASH', entityType: 'LWPOLYLINE' } },
    { kind: 'linear', location: '곡면 캐노피', material: '캐노피', paneId: 'p3', lengthMm: 3527.7, useArea: false, widthMm: 0, sign: 1, count: 1, markup: 0, source: { modeLabel: '선 길이', layer: 'A-CANOPY', entityType: 'LWPOLYLINE' } }
  ];
  const panes = { p2: { label: '정면도' }, p3: { label: '단면도' } };
  const detail = C.buildDetailRows(items, panes);
  const head = detail[0];
  for (const h of ['길이(m)', '폭(mm)', '최종 길이(m)', '종류', '적용 면적(㎡)']) assert.ok(head.includes(h), '상세 헤더 ' + h);
  assert.equal(detail.length, 5);
  const flashRow = detail[3];
  const col = (name) => flashRow[head.indexOf(name)];
  assert.equal(col('종류'), '전개면적'); assert.equal(col('자재'), '후레싱'); near(col('길이(m)'), 8); equalNum(col('폭(mm)'), 350);
  near(col('적용 면적(㎡)'), 2.8); near(col('최종 물량(㎡)'), 2.8); near(col('최종 길이(m)'), 8);
  const canopyRow = detail[4];
  assert.equal(canopyRow[head.indexOf('종류')], '길이'); assert.equal(canopyRow[head.indexOf('적용 면적(㎡)')], '');
  near(canopyRow[head.indexOf('최종 길이(m)')], 3.5277);

  const sum = C.buildSummaryRows(items, { savedAt: '2027-01-02', unit: 'mm', panes: [{ index: 1, label: '정면도', fileName: 'x.dxf', entityCount: 10 }] });
  const flat = sum.map(r => r.join('|')).join('\n');
  assert.ok(flat.includes('길이 합계(m)'));
  assert.ok(flat.includes('할증 반영 최종 물량(㎡)'));
  assert.ok(flat.includes('후레싱'));
  assert.ok(flat.includes('캐노피'));
  // 합계 행: 추가 126 + 2.8 = 128.8, 공제 8.4, 순 120.4
  const totalRow = sum.find(r => r[0] === '합계');
  near(totalRow[1], 128.8, 1e-3); near(totalRow[2], 8.4, 1e-3); near(totalRow[3], 120.4, 1e-3);
  near(totalRow[5], 8 + 3.528, 1e-2);
});

function equalNum(a, b) { assert.ok(Math.abs(Number(a) - b) < 1e-6, a + ' != ' + b); }

test('CSV: BOM + 헤더 + 행 수', () => {
  const csv = C.buildCsv([{ location: 'A, B', material: '징크', vertices: [[0, 0], [1000, 0], [1000, 1000], [0, 1000]], sign: 1, count: 1, slope: { mode: 'none' }, markup: 0 }], {});
  assert.ok(csv.startsWith('\uFEFF'));
  const lines = csv.trim().split('\r\n');
  assert.equal(lines.length, 2);
  assert.ok(lines[1].includes('"A, B"'));
});

test('프로젝트 JSON: 내보내기 → 검증 → 형식 오류 안내', () => {
  const state = {
    unit: 'mm',
    panes: [{ id: 'p1', label: '평면도', docId: 'd1', hidden: new Set(['A-DIM']) }],
    docs: { d1: { name: 'x.dxf', text: '0\nEOF\n' } },
    items: [{ id: 'i1', location: 'A', vertices: [[0, 0], [1, 0], [1, 1]], sign: 1, count: 1 }]
  };
  const proj = C.exportProject(state);
  assert.equal(proj.format, 'cad-area-project');
  assert.deepEqual(proj.panes[0].hidden, ['A-DIM']);
  assert.equal(proj.docs[0].text, '0\nEOF\n');
  assert.equal(C.validateProject(proj).ok, true);
  assert.equal(C.validateProject({ format: 'other' }).ok, false);
  assert.equal(C.validateProject(null).ok, false);
});

test('성능: 샘플 전체 평면 그래프 500ms 이내', () => {
  const doc = C.parseDxf(S.dxf);
  const t0 = Date.now();
  C.buildPlanarGraph(doc, {}, 5);
  const dt = Date.now() - t0;
  assert.ok(dt < 500, 'elapsed ' + dt + 'ms');
});

test('단위 계수: cm 도면(계수 10)을 파싱하면 내부 mm 정규화 → 1,000cm 정사각형이 100㎡', () => {
  const dxf = mkDxf(['0', 'LWPOLYLINE', '8', 'W', '90', '4', '70', '1', '10', '0', '20', '0', '10', '1000', '20', '0', '10', '1000', '20', '1000', '10', '0', '20', '1000']);
  const docMm = C.parseDxf(dxf, 1);
  near(C.getPickCandidates(docMm, {})[0].area / 1e6, 1);
  const docCm = C.parseDxf(dxf, 10);
  near(C.getPickCandidates(docCm, {})[0].area / 1e6, 100);
  assert.equal(docCm.bounds.maxX, 10000);
});
