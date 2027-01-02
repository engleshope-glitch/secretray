#!/usr/bin/env node
/* 내장 샘플 DXF 생성기 — 외장·지붕 샘플 (mm 단위, ASCII DXF AC1015)
 * 사용: node tools/make-sample-dxf.mjs  → ../sample-dxf.js 를 덮어쓴다
 * 구성(가로 배치): 평면도(0~17,800) · 정면도(20,000~34,000) · 단면도(40,500~59,500)
 *  - 일반 LINE 구역(평면 거실/창고/작업장, 정면 벽체) → ② 내부 점 찍기
 *  - 닫힌 LWPOLYLINE(지붕 평면, 테라스, 창호 3, 도어, 단면 게이블) + HATCH(캐노피) + CIRCLE(원형 기둥) → ① 클릭 선택
 *  - ④ 선 길이: 곡면 캐노피 단면(bulge 열린 LWPOLYLINE), ARC 리브, 후레싱 꺾임선(열린 LWPOLYLINE), 지붕 경사 20°
 */
import { writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));

const L = {
  WALL: 'A-WALL', WINDOW: 'A-WINDOW', ROOF: 'A-ROOF', HATCH: 'A-HATCH', DECK: 'A-DECK',
  COL: 'A-COL', TEXT: 'A-TEXT', DIM: 'A-DIM', GRID: 'A-GRID', CANOPY: 'A-CANOPY', FLASH: 'A-FLASH'
};
const LAYERS = [
  [L.WALL, 7], [L.WINDOW, 4], [L.ROOF, 8], [L.HATCH, 3], [L.DECK, 5], [L.COL, 6],
  [L.TEXT, 2], [L.DIM, 1], [L.GRID, 9], [L.CANOPY, 4], [L.FLASH, 6]
];

const out = [];
const f = (n) => (Math.round(n * 10000) / 10000).toString();

function line(layer, x1, y1, x2, y2) {
  out.push('0', 'LINE', '8', layer, '10', f(x1), '20', f(y1), '30', '0.0', '11', f(x2), '21', f(y2), '31', '0.0');
}
function lwpoly(layer, pts, closed) {
  out.push('0', 'LWPOLYLINE', '8', layer, '90', String(pts.length), '70', closed ? '1' : '0');
  for (const p of pts) {
    out.push('10', f(p.x), '20', f(p.y));
    if (p.bulge) out.push('42', f(p.bulge));
  }
}
function circle(layer, cx, cy, r) {
  out.push('0', 'CIRCLE', '8', layer, '10', f(cx), '20', f(cy), '30', '0.0', '40', f(r));
}
function arc(layer, cx, cy, r, a0, a1) {
  out.push('0', 'ARC', '8', layer, '10', f(cx), '20', f(cy), '30', '0.0', '40', f(r), '50', f(a0), '51', f(a1));
}
function text(layer, x, y, h, str, rot) {
  out.push('0', 'TEXT', '8', layer, '10', f(x), '20', f(y), '30', '0.0', '40', f(h), '1', str);
  if (rot) out.push('50', f(rot));
}
function hatchPoly(layer, pts, pattern = 'SOLID') {
  out.push('0', 'HATCH', '8', layer, '100', 'AcDbEntity', '100', 'AcDbHatch',
    '10', '0.0', '20', '0.0', '30', '0.0', '210', '0.0', '220', '0.0', '230', '1.0',
    '2', pattern, '70', '1', '71', '0', '91', '1', '92', '2', '72', '0', '73', '1', '93', String(pts.length));
  for (const p of pts) out.push('10', f(p[0]), '20', f(p[1]));
  out.push('97', '0', '75', '0', '76', '1', '98', '0');
}

// ───────────── 1) 평면도 ─────────────
// 지붕 평면 투영(닫힌 LWPOLYLINE) — 경사 보정 20° 데모용: 13,000 × 9,000 = 117.0㎡
lwpoly(L.ROOF, [
  { x: -500, y: 1500 }, { x: 12500, y: 1500 }, { x: 12500, y: 10500 }, { x: -500, y: 10500 }
], true);
// 건물 외곽(LINE) 12,000 × 8,000 + 내부 칸막이 → 15㎡ / 25㎡ / 56㎡
line(L.WALL, 0, 2000, 12000, 2000);
line(L.WALL, 12000, 2000, 12000, 10000);
line(L.WALL, 12000, 10000, 0, 10000);
line(L.WALL, 0, 10000, 0, 2000);
line(L.WALL, 5000, 2000, 5000, 10000);
line(L.WALL, 0, 5000, 5000, 5000);
// 테라스(닫힌 LWPOLYLINE) 3,000 × 2,500 = 7.5㎡
lwpoly(L.DECK, [{ x: 13000, y: 2000 }, { x: 16000, y: 2000 }, { x: 16000, y: 4500 }, { x: 13000, y: 4500 }], true);
// 현관 캐노피(해치) 3,200 × 1,200 = 3.84㎡
hatchPoly(L.HATCH, [[13000, 6000], [16200, 6000], [16200, 7200], [13000, 7200]]);
// 원형 기둥(원) Ø1,200 → 1.130973㎡
circle(L.COL, 14600, 8600, 600);
// 라벨
text(L.TEXT, 0, 10800, 350, '평면도');
text(L.TEXT, 2400, 3350, 200, '거실');
text(L.TEXT, 1900, 7400, 200, '창고');
text(L.TEXT, 7800, 5900, 200, '작업장');
text(L.TEXT, 13900, 3050, 170, '테라스');
text(L.TEXT, 13150, 7450, 150, '현관 캐노피');
text(L.TEXT, 13850, 7850, 140, '원형 기둥 Ø1200');
// 치수선(레이어 OFF 데모)
line(L.DIM, 0, 900, 12000, 900);
line(L.DIM, 0, 900, 0, 1700);
line(L.DIM, 12000, 900, 12000, 1700);
text(L.DIM, 5500, 1050, 200, '12,000');
line(L.DIM, 17200, 2000, 17200, 10000);
line(L.DIM, 16600, 2000, 17300, 2000);
line(L.DIM, 16600, 10000, 17300, 10000);
text(L.DIM, 17500, 5600, 200, '8,000', 90);

// ───────────── 2) 정면도 (x 20,000~34,000) ─────────────
line(L.WALL, 20000, 2000, 34000, 2000);
line(L.WALL, 34000, 2000, 34000, 11000);
line(L.WALL, 34000, 11000, 20000, 11000);
line(L.WALL, 20000, 11000, 20000, 2000);
// 창호 3개소 (닫힌 LWPOLYLINE, 2,000 × 1,400 = 2.8㎡)
for (const wx of [21000, 25000, 29000]) {
  lwpoly(L.WINDOW, [{ x: wx, y: 5600 }, { x: wx + 2000, y: 5600 }, { x: wx + 2000, y: 7000 }, { x: wx, y: 7000 }], true);
}
// 현관 도어 1,800 × 2,340 = 4.212㎡ (바닥선과 60mm 띄워 내부 점 추적에서 벽체에 붙지 않게 함)
lwpoly(L.WINDOW, [{ x: 23500, y: 2060 }, { x: 25300, y: 2060 }, { x: 25300, y: 4400 }, { x: 23500, y: 4400 }], true);
// 현관 캐노피 띠장 (HATCH) 8,000 × 500 = 4.0㎡
hatchPoly(L.HATCH, [[22000, 4700], [30000, 4700], [30000, 5200], [22000, 5200]]);
text(L.TEXT, 20000, 11400, 350, '정면도');
text(L.TEXT, 21000, 7350, 160, '창호 2000×1400 (3개소)');
text(L.TEXT, 23800, 3200, 170, '현관 도어');
text(L.TEXT, 22200, 5350, 140, '현관 캐노피 띠장');
line(L.DIM, 20000, 1100, 34000, 1100);
line(L.DIM, 20000, 1100, 20000, 1750);
line(L.DIM, 34000, 1100, 34000, 1750);
text(L.DIM, 26500, 650, 200, '14,000');

// ───────────── 3) 단면도 (x 40,500~59,500, 지붕 경사 20°) ─────────────
const S = 44000;
const RIDGE_Y = 6000 + 7000 * Math.tan(20 * Math.PI / 180); // 8547.79
// 박공 벽체(닫힌 LWPOLYLINE) — 사다리꼴+삼각형 73.84㎡
lwpoly(L.ROOF, [
  { x: S, y: 2000 }, { x: S + 14000, y: 2000 }, { x: S + 14000, y: 6000 },
  { x: S + 7000, y: RIDGE_Y }, { x: S, y: 6000 }
], true);
// 천장선(LINE) → 아래 직사각형 56㎡ / 위 삼각형 17.84㎡ 로 분할
line(L.WALL, S, 6000, S + 14000, 6000);
// 지붕 두께 250mm 안쪽 선 (천장선 아래로 내려가지 않게 천장 교차점에서 자른다)
const insetX = 250 / Math.tan(20 * Math.PI / 180); // 686.87
line(L.ROOF, S + insetX, 6000, S + 7000, RIDGE_Y - 250);
line(L.ROOF, S + 7000, RIDGE_Y - 250, S + 14000 - insetX, 6000);
line(L.ROOF, S + insetX, 6000, S + insetX, 6000 + insetX * Math.tan(20 * Math.PI / 180));
line(L.ROOF, S + 14000 - insetX, 6000, S + 14000 - insetX, 6000 + insetX * Math.tan(20 * Math.PI / 180));
line(L.ROOF, S + 7000, RIDGE_Y - 250, S + 7000, RIDGE_Y);
// 지반선
line(L.GRID, S - 800, 1900, S + 14800, 1900);
// ★ 곡면 캐노피 단면선 (열린 LWPOLYLINE + bulge: 호 길이 정확 계산 대상)
lwpoly(L.CANOPY, [{ x: S, y: 5350, bulge: -0.42 }, { x: S - 3500, y: 4700 }], false);
// ★ 곡면 캐노피 리브 (ARC)
arc(L.CANOPY, S - 2000, 4000, 1400, 80, 140);
// ★ 후레싱 꺾임선 (열린 LWPOLYLINE, 지붕 능선→처마→수직 꺾임)
lwpoly(L.FLASH, [{ x: S + 6930, y: RIDGE_Y + 141 }, { x: S - 60, y: 6140 }, { x: S - 60, y: 5650 }], false);
// 라벨
text(L.TEXT, S, 9150, 350, '단면도');
text(L.TEXT, S + 8200, 7650, 220, '경사 20°');
text(L.TEXT, S + 5800, 8950, 160, 'RH 8,548');
text(L.TEXT, S - 4100, 5750, 170, '곡면 캐노피');
text(L.TEXT, S + 1500, 7500, 180, '후레싱', 20);
text(L.TEXT, S + 6000, 5500, 160, '천장');
line(L.DIM, S + 15200, 2000, S + 15200, RIDGE_Y);
line(L.DIM, S + 14150, 2000, S + 15300, 2000);
line(L.DIM, S + 14150, RIDGE_Y, S + 15300, RIDGE_Y);
text(L.DIM, S + 15450, 5200, 200, '8,548', 90);

// ───────────── 조립 ─────────────
const parts = [];
parts.push('0', 'SECTION', '2', 'HEADER', '9', '$ACADVER', '1', 'AC1015', '9', '$INSUNITS', '70', '4', '9', '$DWGCODEPAGE', '3', 'ANSI_949', '0', 'ENDSEC');
parts.push('0', 'SECTION', '2', 'TABLES', '0', 'TABLE', '2', 'LAYER', '70', String(LAYERS.length));
for (const [name, color] of LAYERS) {
  parts.push('0', 'LAYER', '2', name, '70', '0', '62', String(color), '6', 'CONTINUOUS');
}
parts.push('0', 'ENDTAB', '0', 'ENDSEC');
parts.push('0', 'SECTION', '2', 'ENTITIES');
parts.push(...out);
parts.push('0', 'ENDSEC', '0', 'EOF');

const dxf = parts.join('\n') + '\n';

const regions = [
  { label: '평면도', minX: -1100, maxX: 18300, minY: 300, maxY: 11400 },
  { label: '정면도', minX: 19500, maxX: 34500, minY: 300, maxY: 12000 },
  { label: '단면도', minX: 39500, maxX: 60100, minY: 1400, maxY: 9700 }
];

const js = `/*! 내장 샘플 도면 — 외장·지붕 샘플 DXF (mm 단위, ASCII DXF AC1015)
 *  tools/make-sample-dxf.mjs 로 생성. 직접 고치지 말고 생성기를 고쳐 다시 만든다.
 *  평면도 · 정면도(창호 포함) · 단면도(지붕 경사 20°, 곡면 캐노피 bulge, ARC, 후레싱 꺾임선) 수록.
 */
(function (root, factory) {
  if (typeof module === 'object' && module.exports) module.exports = factory();
  else root.CadSample = factory();
})(typeof self !== 'undefined' ? self : this, function () {
  var DXF = ${JSON.stringify(dxf)};
  var REGIONS = ${JSON.stringify(regions, null, 2)};
  return { name: '외장·지붕 샘플.dxf', dxf: DXF, regions: REGIONS };
});
`;
writeFileSync(join(here, '..', 'sample-dxf.js'), js, 'utf8');
console.log('sample-dxf.js written:', dxf.length, 'chars,', dxf.split('\n').length, 'lines');
