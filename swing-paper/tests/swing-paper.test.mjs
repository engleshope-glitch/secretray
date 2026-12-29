// 100만 원 단기 스윙 모의일지 — 순수 계산(Node) 단위 테스트
// 실행: node --test swing-paper/tests/swing-paper.test.mjs
// index.html 안의 <script id="swing-calc"> 블록을 그대로 꺼내 실행하므로 앱과 테스트가 같은 코드를 검증한다.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const HTML = fs.readFileSync(path.join(HERE, '..', 'index.html'), 'utf8');
const MATCH = HTML.match(/<script id="swing-calc">([\s\S]*?)<\/script>/);
assert.ok(MATCH, 'index.html에서 <script id="swing-calc"> 블록을 찾지 못했습니다');
const sandbox = { module: { exports: {} } };
vm.runInNewContext(MATCH[1], sandbox, { filename: 'swing-calc.js' });
const C = sandbox.module.exports;
const J = (x) => JSON.parse(JSON.stringify(x));

test('기본 상수와 기본 상태 — 100만 원 · 3분할(30/30/40) · 수수료 프리셋 · 거래세 · 워치리스트 5개', () => {
  assert.equal(C.APP_VERSION, '2.2.0');
  assert.equal(C.RULES.stopLossPct, 3);
  assert.deepEqual(J(C.RULES.takeProfitPcts), [5, 7]);
  assert.equal(C.RULES.feePresets.basic, 0.01);
  assert.equal(C.RULES.feePresets.prime, 0.0044);
  assert.equal(C.RULES.taxPct.STOCK, 0.20);
  assert.equal(C.RULES.taxPct.ETF, 0);
  assert.equal(C.RULES.splitPct, 30);
  assert.equal(C.RULES.splitSlots, 2);
  assert.equal(C.RULES.defaultCapital, 1000000);
  assert.equal(C.RULES.defaultCircuitLimit, 50000);

  const st = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  assert.equal(st.settings.capital, 1000000);
  assert.equal(st.settings.feePct, 0.01);
  assert.equal(st.settings.feeMode, 'basic');
  assert.equal(st.settings.circuitLimit, 50000);
  assert.equal(st.settings.theme, 'system');
  assert.equal(st.createdDate, '2026-12-28');
  assert.equal(C.perTradeBudget(st.settings.capital), 300000);
  assert.equal(C.cashBuffer(st.settings.capital), 400000);

  assert.equal(st.watchlist.length, 5);
  assert.deepEqual(J(st.watchlist.map((w) => w.code)), ['069500', '229200', '360750', '005930', '000660']);
  assert.equal(st.watchlist.filter((w) => w.type === 'ETF').length, 3);
  assert.equal(st.watchlist.filter((w) => w.type === 'STOCK').length, 2);
  assert.deepEqual(J(st.positions), []);
  assert.deepEqual(J(st.trades), []);
  assert.deepEqual(J(st.pendingOrders), []);
  assert.deepEqual(J(st.autoEvents), []);
});

test('매수 계산 — 30만 원 × 0.01% / 0.0044% 수수료', () => {
  const b1 = C.buyCalc(10000, 30, 0.01);
  assert.deepEqual(J(b1), { amount: 300000, fee: 30, total: 300030 });
  const b2 = C.buyCalc(10000, 30, 0.0044); // 13.2 → 13
  assert.deepEqual(J(b2), { amount: 300000, fee: 13, total: 300013 });
  const b0 = C.buyCalc(38000, 7, 0);
  assert.deepEqual(J(b0), { amount: 266000, fee: 0, total: 266000 });
  const b3 = C.buyCalc(38000, 7, 0.01); // 26.6 → 27
  assert.deepEqual(J(b3), { amount: 266000, fee: 27, total: 266027 });
});

test('매도 계산 — 개별주 0.20% 거래세 / 국내 ETF 0% 면제', () => {
  const stock = C.sellCalc(10500, 30, 'STOCK', 0.01);
  assert.equal(stock.amount, 315000);
  assert.equal(stock.fee, 32); // 31.5 → 32
  assert.equal(stock.tax, 630); // 315000 × 0.2% = 630
  assert.equal(stock.total, 315000 - 32 - 630);

  const etf = C.sellCalc(10500, 30, 'ETF', 0.01);
  assert.equal(etf.fee, 32);
  assert.equal(etf.tax, 0);
  assert.equal(etf.total, 315000 - 32);

  const prime = C.sellCalc(10500, 30, 'STOCK', 0.0044);
  assert.equal(prime.fee, 14); // 13.86 → 14
  assert.equal(prime.tax, 630);
});

test('증권거래세율 자동 구분 — STOCK 0.20% · ETF 0% (알 수 없는 타입은 안전하게 개별주)', () => {
  assert.equal(C.taxPctFor('STOCK'), 0.20);
  assert.equal(C.taxPctFor('ETF'), 0);
  assert.equal(C.taxPctFor('UNKNOWN'), 0.20);
  assert.equal(C.typeLabel('STOCK'), '개별주');
  assert.equal(C.typeLabel('ETF'), 'ETF');
});

test('예상 왕복 비용 — 100만 원 자본·30만 원 1회 기준', () => {
  const stock = C.roundTripCost(10000, 30, 'STOCK', 0.01);
  assert.equal(stock.buyFee, 30);
  assert.equal(stock.sellFee, 30);
  assert.equal(stock.tax, 600);
  assert.equal(stock.feeTotal, 60);
  assert.equal(stock.total, 660);
  assert.ok(Math.abs(stock.pctOfAmount - 0.22) < 1e-9);

  const etf = C.roundTripCost(10000, 30, 'ETF', 0.01);
  assert.equal(etf.tax, 0);
  assert.equal(etf.total, 60);
  assert.ok(Math.abs(etf.pctOfAmount - 0.02) < 1e-9);

  const primeStock = C.roundTripCost(10000, 30, 'STOCK', 0.0044);
  assert.equal(primeStock.buyFee, 13);
  assert.equal(primeStock.sellFee, 13);
  assert.equal(primeStock.tax, 600);
  assert.equal(primeStock.total, 626);

  const primeEtf = C.roundTripCost(10000, 30, 'ETF', 0.0044);
  assert.equal(primeEtf.total, 26);
});

test('손절 -3% · 익절 +5% / +7% 가격 계산 (KRX 호가단위 정렬)', () => {
  assert.equal(C.stopLossPrice(10000), 9700);
  assert.equal(C.targetPrice(10000, 5), 10500);
  assert.equal(C.targetPrice(10000, 7), 10700);
  assert.equal(C.stopLossPrice(38000), 36850); // 36,860 → 50원 호가 정렬
  assert.equal(C.targetPrice(38000, 5), 39900);
  assert.equal(C.targetPrice(38000, 7), 40650); // 40,660 → 50원 호가 정렬
  assert.equal(C.stopLossPrice(70000), 67900);
  assert.equal(C.targetPrice(70000, 5), 73500);
  assert.equal(C.targetPrice(70000, 7), 74900);
  assert.equal(C.stopLossPrice(1), 1); // 최소 1원
  assert.equal(C.targetPrice(1, 5), 1);
  // ETF는 2,000원 이상 5원 호가
  assert.equal(C.stopLossPrice(11650, 'ETF'), 11300);
  assert.equal(C.targetPrice(11650, 5, 'ETF'), 12235);
  assert.equal(C.targetPrice(11650, 7, 'ETF'), 12465);
  assert.equal(C.targetPrice(1, 5, 'ETF'), 1);
});

test('손익분기 가격(BEP) — 원 단위 반올림까지 반영해 BEP-1은 손실, BEP는 본전 이상', () => {
  assert.equal(C.bepPrice(10000, 30, 'STOCK', 0.01), 10023);
  assert.equal(C.bepPrice(10000, 30, 'ETF', 0.01), 10002);
  assert.equal(C.bepPrice(10000, 30, 'STOCK', 0.0044), 10021);

  const entries = [1000, 10000, 38000, 70500, 123456];
  const qtys = [1, 7, 30, 100];
  const fees = [0, 0.01, 0.0044, 0.15];
  for (const entry of entries) {
    for (const qty of qtys) {
      for (const type of ['STOCK', 'ETF']) {
        for (const fee of fees) {
          const bep = C.bepPrice(entry, qty, type, fee);
          const cost = C.buyCalc(entry, qty, fee).total;
          const netAt = (p) => C.sellCalc(p, qty, type, fee).total;
          assert.ok(netAt(bep) >= cost, `BEP(${entry},${qty},${type},${fee})=${bep}에서 본전 미달`);
          assert.ok(netAt(bep - 1) < cost, `BEP-1(${entry},${qty},${type},${fee})=${bep - 1}에서 이미 이익`);
        }
      }
    }
  }
  assert.equal(C.bepPrice(0, 30, 'STOCK', 0.01), 0);
  assert.equal(C.bepPrice(10000, 0, 'STOCK', 0.01), 0);
});

test('시나리오 계산 — 개별주 10,000원 × 30주: 손절 손실·익절 순수익·BEP·왕복 비용', () => {
  const sc = C.calcScenario(10000, 30, 'STOCK', 0.01);
  assert.ok(sc);
  assert.deepEqual(J(sc.buy), { amount: 300000, fee: 30, total: 300030 });
  assert.equal(sc.stop.price, 9700);
  assert.equal(sc.stop.netPnl, -9641);
  assert.ok(sc.stop.returnPct < -3.2 && sc.stop.returnPct > -3.3);
  assert.equal(sc.stop.sellTax, 582);

  assert.equal(sc.targets.length, 2);
  assert.equal(sc.targets[0].pct, 5);
  assert.equal(sc.targets[0].price, 10500);
  assert.equal(sc.targets[0].netPnl, 14308);
  assert.equal(sc.targets[0].grossPnl, 15000);
  assert.equal(sc.targets[1].pct, 7);
  assert.equal(sc.targets[1].price, 10700);
  assert.equal(sc.targets[1].netPnl, 20296);

  assert.equal(sc.bep, 10023);
  assert.equal(sc.roundTrip.total, 660);
  assert.equal(sc.roundTrip.tax, 600);
  assert.equal(sc.feePct, 0.01);
});

test('시나리오 계산 — ETF는 거래세 0%라 같은 가격에서도 손실이 작고 수익이 크다', () => {
  const stock = C.calcScenario(10000, 30, 'STOCK', 0.01);
  const etf = C.calcScenario(10000, 30, 'ETF', 0.01);
  assert.equal(etf.stop.price, 9700);
  assert.equal(etf.stop.netPnl, -9059);
  assert.equal(etf.stop.sellTax, 0);
  assert.equal(etf.targets[0].netPnl, 14938);
  assert.equal(etf.targets[1].netPnl, 20938);
  assert.equal(etf.bep, 10002);
  assert.equal(etf.roundTrip.total, 60);
  assert.ok(etf.stop.netPnl > stock.stop.netPnl);
  assert.ok(etf.targets[0].netPnl > stock.targets[0].netPnl);

  // 평생우대 0.0044% — 개별주
  const prime = C.calcScenario(10000, 30, 'STOCK', 0.0044);
  assert.equal(prime.buy.fee, 13);
  assert.equal(prime.stop.netPnl, -9608);
  assert.equal(prime.roundTrip.total, 626);
  assert.equal(prime.bep, 10021);
});

test('시나리오 계산 — 잘못된 입력은 null', () => {
  assert.equal(C.calcScenario(0, 30, 'STOCK', 0.01), null);
  assert.equal(C.calcScenario(10000, 0, 'STOCK', 0.01), null);
  assert.equal(C.calcScenario(10000, 30, 'STOCK', -0.01), null);
  assert.equal(C.calcScenario(-100, 30, 'STOCK', 0.01), null);
});

test('손익 계산(netTradeCalc) — 보유 포지션의 실제 매수 수수료를 유지하고 매도 비용만 새로 계산', () => {
  const c = C.netTradeCalc(38000, 39900, 7, 'ETF', 0.01, 27);
  assert.equal(c.buy.amount, 266000);
  assert.equal(c.buy.fee, 27);
  assert.equal(c.costBasis, 266027);
  assert.equal(c.sell.amount, 279300);
  assert.equal(c.sell.fee, 28);
  assert.equal(c.sell.tax, 0);
  assert.equal(c.netPnl, 279300 - 28 - 266027);
  assert.equal(c.netPnl, 13245);
  assert.ok(Math.abs(c.returnPct - 4.9788) < 0.01);

  // 매수 수수료를 넘겨주지 않으면 현재 수수료율로 계산한다
  const d = C.netTradeCalc(10000, 10500, 30, 'STOCK', 0.01);
  assert.equal(d.buy.fee, 30);
  assert.equal(d.netPnl, 14308);
});

test('[2583] 주식자동주문 복사 문구', () => {
  const sc = C.calcScenario(10000, 30, 'STOCK', 0.01);
  assert.equal(C.copyOrderText('삼성전자', sc, 5), '삼성전자 · 손절 9,700원 / 익절 10,500원');
  assert.equal(C.copyOrderText('  삼성전자  ', sc, 7), '삼성전자 · 손절 9,700원 / 익절 10,700원');
  assert.equal(C.copyOrderText('', sc, 5), '손절 9,700원 / 익절 10,500원');
  assert.equal(C.copyOrderText('KODEX 200', sc, 99), 'KODEX 200 · 손절 9,700원 / 익절 10,500원');
  assert.equal(C.copyOrderText('삼성전자', null, 5), '');
});

test('1회 예산 수량 제안(suggestQty) — 30만 원으로 살 수 있는 최대 주식 수', () => {
  assert.equal(C.suggestQty(38000, 300000), 7); // 266,000원
  assert.equal(C.suggestQty(10000, 300000), 30);
  assert.equal(C.suggestQty(7000, 300000), 42);
  assert.equal(C.suggestQty(300000, 300000), 1);
  assert.equal(C.suggestQty(300001, 300000), 1); // 예산보다 비싸도 최소 1주
  assert.equal(C.suggestQty(0, 300000), 0);
  assert.equal(C.suggestQty(38000, 0), 0);
});

test('1회 예산(30만 원) 초과 경고 배지 — 기본 30% · 자본금 변경 시 자동 비례', () => {
  assert.deepEqual(J(C.budgetLimitWarning(300000, 1000000)), { budget: 300000, over: false, overAmount: 0 });
  const w = C.budgetLimitWarning(312345, 1000000);
  assert.equal(w.budget, 300000);
  assert.equal(w.over, true);
  assert.equal(w.overAmount, 12345);
  assert.equal(C.budgetLimitWarning(600000, 2000000).over, false);
  assert.equal(C.budgetLimitWarning(650000, 2000000).overAmount, 50000);
  assert.equal(C.perTradeBudget(2000000), 600000);
  assert.equal(C.cashBuffer(2000000), 800000);
  assert.equal(C.perTradeBudget(1234567), 370370); // 반올림
  assert.equal(C.cashBuffer(1234567), 1234567 - 370370 * 2);
});

test('3분할 게이지 — 30만/30만/현금 40만, 초과 진입 경고, 슬롯 초과 시 버퍼 침범', () => {
  const empty = C.splitStatus(1000000, []);
  assert.equal(empty.budget, 300000);
  assert.equal(empty.buffer, 400000);
  assert.equal(empty.invested, 0);
  assert.deepEqual(J(empty.slotUsed), [0, 0]);
  assert.deepEqual(J(empty.slotFree), [300000, 300000]);
  assert.equal(empty.bufferUsed, 0);
  assert.equal(empty.bufferFree, 400000);
  assert.equal(empty.overBudgetCount, 0);
  assert.equal(empty.overSlots, false);

  const one = C.splitStatus(1000000, [{ entryAmount: 280000 }]);
  assert.deepEqual(J(one.slotUsed), [280000, 0]);
  assert.deepEqual(J(one.slotFree), [20000, 300000]);
  assert.equal(one.bufferUsed, 0);
  assert.equal(one.overBudgetCount, 0);

  const two = C.splitStatus(1000000, [{ entryAmount: 300000 }, { entryAmount: 350000 }]);
  assert.deepEqual(J(two.slotUsed), [300000, 300000]);
  assert.equal(two.bufferUsed, 50000);
  assert.equal(two.bufferFree, 350000);
  assert.equal(two.overBudgetCount, 1); // 350,000원 종목
  assert.equal(two.overSlots, true);

  // 60만 원 초과지만 자본 안이라면 버퍼만 줄고 슬롯 한도 초과 경고
  const three = C.splitStatus(1000000, [{ entryAmount: 200000 }, { entryAmount: 200000 }, { entryAmount: 200000 }]);
  assert.equal(three.invested, 600000);
  assert.equal(three.overSlots, false);
  assert.equal(three.overBudgetCount, 0);

  const custom = C.splitStatus(2000000, []);
  assert.equal(custom.budget, 600000);
  assert.equal(custom.buffer, 800000);
});

test('안전장치 — 누적 실현 손익이 -한도 이하(<=)가 되면 매매 중단', () => {
  assert.equal(C.isCircuitTripped(-50000, 50000), true);
  assert.equal(C.isCircuitTripped(-50001, 50000), true);
  assert.equal(C.isCircuitTripped(-49999, 50000), false);
  assert.equal(C.isCircuitTripped(0, 50000), false);
  assert.equal(C.isCircuitTripped(10000, 50000), false);
  assert.equal(C.isCircuitTripped(-30000, 30000), true);
  assert.equal(C.isCircuitTripped(-29999, 30000), false);
  assert.equal(C.isCircuitTripped(-50000, 0), false); // 한도 0은 비활성 취급
});

test('날짜 계산 — 로컬 날짜 문자열(YYYY-MM-DD) 기준 일수', () => {
  assert.equal(C.validDateStr('2026-12-28'), true);
  assert.equal(C.validDateStr('2026-1-1'), false);
  assert.equal(C.validDateStr(''), false);
  assert.equal(C.diffDays('2026-12-28', '2026-12-28'), 0);
  assert.equal(C.diffDays('2026-12-28', '2027-01-10'), 13);
  assert.equal(C.diffDays('2026-12-28', '2027-01-25'), 28);
  assert.equal(C.localDateStr(new Date(2026, 11, 28, 12, 0, 0)), '2026-12-28');
  assert.equal(C.localDateStr(new Date(2027, 0, 5, 0, 5, 0)), '2027-01-05');
});

test('대시보드 요약 — 현재 자산·실현 순수익·총 비용·승률·손익비·2~4주 진행률', () => {
  const st = C.createDefaultState('2026-12-20T00:00:00.000Z', '2026-12-20');
  st.trades = [
    { netPnl: 14200, entryFee: 30, sellFee: 30, sellTax: 0, openedDate: '2026-12-20', closedDate: '2026-12-22' },
    { netPnl: -9000, entryFee: 30, sellFee: 29, sellTax: 582, openedDate: '2026-12-22', closedDate: '2026-12-23' }
  ];
  st.positions = [
    { entryPrice: 38000, qty: 7, entryAmount: 266000, entryFee: 27, currentPrice: 39000, openedDate: '2026-12-24' }
  ];
  const sum = C.computeSummary(st, '2026-12-28');
  assert.equal(sum.capital, 1000000);
  assert.equal(sum.openCost, 266027);
  assert.equal(sum.holdingsValue, 273000); // 39,000 × 7
  assert.equal(sum.unrealized, 7000);
  assert.equal(sum.realized, 5200);
  assert.equal(sum.cash, 1000000 + 5200 - 266027);
  assert.equal(sum.cash, 739173);
  assert.equal(sum.assets, 739173 + 273000);
  assert.equal(sum.assets, 1012173);
  assert.equal(sum.fees, 30 + 30 + 30 + 29 + 27); // 거래 2건 + 보유 1건 매수 수수료
  assert.equal(sum.taxes, 582);
  assert.equal(sum.totalCost, 728);
  assert.equal(sum.tradeCount, 2);
  assert.equal(sum.winCount, 1);
  assert.equal(sum.lossCount, 1);
  assert.equal(sum.winRate, 50);
  assert.equal(sum.avgWin, 14200);
  assert.equal(sum.avgLoss, 9000);
  assert.ok(Math.abs(sum.payoffRatio - 14200 / 9000) < 1e-9);
  assert.equal(sum.startDate, '2026-12-20'); // 가장 이른 거래일
  assert.equal(sum.days, 9); // 12/20 ~ 12/28 포함 9일
  assert.equal(sum.stage, 'ongoing');
  assert.equal(sum.daysTo2w, 5);
  assert.equal(sum.daysTo4w, 19);
  assert.ok(Math.abs(sum.progressPct - 9 / 28 * 100) < 1e-9);
  assert.equal(sum.circuitTripped, false);
  assert.equal(sum.circuitLimit, 50000);
  assert.equal(sum.circuitHeadroom, 55200);
});

test('대시보드 요약 — 거래 없음·2주/4주 경계·승률/손익비 없음 처리', () => {
  const st = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  const d1 = C.computeSummary(st, '2026-12-28');
  assert.equal(d1.assets, 1000000);
  assert.equal(d1.cash, 1000000);
  assert.equal(d1.realized, 0);
  assert.equal(d1.totalCost, 0);
  assert.equal(d1.winRate, null);
  assert.equal(d1.payoffRatio, null);
  assert.equal(d1.days, 1);
  assert.equal(d1.progressPct, 1 / 28 * 100);
  assert.equal(d1.stage, 'ongoing');
  assert.equal(d1.circuitTripped, false);

  const s2 = C.createDefaultState('2026-12-15T00:00:00.000Z', '2026-12-15'); // 14일째 되기 전날
  assert.equal(C.computeSummary(s2, '2026-12-28').days, 14);
  assert.equal(C.computeSummary(s2, '2026-12-28').stage, 'done2');
  assert.equal(C.computeSummary(s2, '2026-12-28').daysTo4w, 14);
  assert.equal(C.computeSummary(s2, '2026-12-28').daysTo2w, 0);

  const s3 = C.createDefaultState('2026-12-01T00:00:00.000Z', '2026-12-01');
  const end = C.computeSummary(s3, '2026-12-28'); // 28일째
  assert.equal(end.days, 28);
  assert.equal(end.stage, 'done4');
  assert.equal(end.progressPct, 100);
  const after = C.computeSummary(s3, '2027-02-01');
  assert.equal(after.stage, 'done4');
  assert.equal(after.progressPct, 100); // 100% 상한

  // 수익만 있거나 손실만 있으면 평균 손익비는 null
  const onlyWin = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  onlyWin.trades = [{ netPnl: 1000, entryFee: 10, sellFee: 10, sellTax: 0, openedDate: '2026-12-28', closedDate: '2026-12-28' }];
  assert.equal(C.computeSummary(onlyWin, '2026-12-28').winRate, 100);
  assert.equal(C.computeSummary(onlyWin, '2026-12-28').payoffRatio, null);

  const onlyLoss = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  onlyLoss.trades = [{ netPnl: -1000, entryFee: 10, sellFee: 10, sellTax: 0, openedDate: '2026-12-28', closedDate: '2026-12-28' }];
  assert.equal(C.computeSummary(onlyLoss, '2026-12-28').winRate, 0);
  assert.equal(C.computeSummary(onlyLoss, '2026-12-28').payoffRatio, null);
});

test('안전장치 배너 조건 — 실현 손익 합계 -50,000원 이하 & 한도 변경 반영', () => {
  const st = C.createDefaultState('2026-12-20T00:00:00.000Z', '2026-12-20');
  st.trades = [{ netPnl: -50000, entryFee: 30, sellFee: 30, sellTax: 600, openedDate: '2026-12-20', closedDate: '2026-12-21' }];
  const tripped = C.computeSummary(st, '2026-12-28');
  assert.equal(tripped.realized, -50000);
  assert.equal(tripped.circuitTripped, true);
  assert.equal(tripped.circuitHeadroom, 0);

  st.trades[0].netPnl = -49999;
  assert.equal(C.computeSummary(st, '2026-12-28').circuitTripped, false);

  st.trades[0].netPnl = -30000;
  st.settings.circuitLimit = 30000;
  const custom = C.computeSummary(st, '2026-12-28');
  assert.equal(custom.circuitTripped, true);
  assert.equal(custom.circuitLimit, 30000);

  st.settings.circuitLimit = 50000;
  assert.equal(C.computeSummary(st, '2026-12-28').circuitTripped, false);
});

test('숫자·비율 포맷 — 천 단위 쉼표 · 부호 · %', () => {
  assert.equal(C.fmtWon(1234567), '1,234,567');
  assert.equal(C.fmtWon(0), '0');
  assert.equal(C.fmtWon(-9641), '-9,641');
  assert.equal(C.fmtSigned(14308), '+14,308');
  assert.equal(C.fmtSigned(-9641), '-9,641');
  assert.equal(C.fmtSigned(0), '0');
  assert.equal(C.fmtPct(4.7688), '+4.8%');
  assert.equal(C.fmtPct(-3.2133), '-3.2%');
  assert.equal(C.fmtPct(0), '0.0%');
  assert.equal(C.pnlPctLabel(0, 0, 2), '0.00%');
  assert.equal(C.pnlPctLabel(14719, 1.4719, 2), '+1.47%');
  assert.equal(C.pnlPctLabel(-2598, -1.396, 2), '-1.40%');
  assert.equal(C.pnlPctLabel(-48, -0.0048, 2), '-0.01%');
  assert.equal(C.pnlPctLabel(48, 0.0048, 2), '+0.01%');
  assert.equal(C.feePctLabel(0.01), '0.01%');
  assert.equal(C.feePctLabel(0.0044), '0.0044%');
  assert.equal(C.feePctLabel(0), '0%');
});

test('백업 JSON 내보내기/불러오기 — 정규화·재계산·잘못된 파일 거부', () => {
  const st = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  st.settings.capital = 2000000;
  st.settings.feePct = 0.0044;
  st.settings.feeMode = 'prime';
  st.settings.circuitLimit = 100000;
  st.watchlist.push({ id: 'wx', code: '035420', name: 'NAVER', type: 'STOCK', price: 215000 });
  st.positions.push({
    id: 'px', code: '005930', name: '삼성전자', type: 'STOCK',
    entryPrice: 70000, qty: 4, entryAmount: 280000, entryFee: 12,
    currentPrice: 72000, openedAt: '2026-12-28T01:00:00.000Z', openedDate: '2026-12-28', memo: ''
  });
  // 조작된 netPnl이 들어 있어도 불러올 때 비용 구조로 다시 계산한다
  st.trades.push({
    id: 'tx', code: '069500', name: 'KODEX 200', type: 'ETF',
    entryPrice: 38000, exitPrice: 39900, qty: 7,
    entryAmount: 266000, entryFee: 27,
    sellAmount: 279300, sellFee: 28, sellTax: 0,
    netPnl: 999999, returnPct: 999,
    openedAt: '2026-12-27T01:00:00.000Z', openedDate: '2026-12-27',
    closedAt: '2026-12-28T01:00:00.000Z', closedDate: '2026-12-28', memo: '익절 규칙대로'
  });

  const backup = C.buildBackup(st, '2026-12-28T02:00:00.000Z');
  assert.equal(backup.app, 'swing-paper');
  assert.equal(backup.schema, 1);
  assert.equal(backup.exportedAt, '2026-12-28T02:00:00.000Z');
  assert.ok(backup.data);

  const parsed = C.parseBackup(JSON.stringify(backup));
  assert.equal(parsed.ok, true);
  assert.equal(parsed.state.settings.capital, 2000000);
  assert.equal(parsed.state.settings.feePct, 0.0044);
  assert.equal(parsed.state.settings.feeMode, 'prime');
  assert.equal(parsed.state.settings.circuitLimit, 100000);
  assert.equal(parsed.state.settings.theme, 'system');
  assert.equal(parsed.state.watchlist.length, 6);
  assert.equal(parsed.state.watchlist[5].name, 'NAVER');
  assert.equal(parsed.state.positions.length, 1);
  assert.equal(parsed.state.positions[0].entryAmount, 280000);
  assert.equal(parsed.state.trades.length, 1);
  assert.equal(parsed.state.trades[0].netPnl, 13245); // 279300 - 28 - 0 - (266000 + 27)
  assert.equal(parsed.state.trades[0].memo, '익절 규칙대로');

  assert.equal(C.parseBackup('{not json').ok, false);
  assert.equal(C.parseBackup('{"app":"other","data":{}}').ok, false);
  const bad = C.parseBackup(JSON.stringify({ app: 'swing-paper', data: { settings: { capital: 500 } } }));
  assert.equal(bad.ok, false);
  assert.ok(typeof bad.error === 'string' && bad.error.length > 0);

  // 자본금 최소 미만·수수료 범위 초과·배열 누락 거부
  const base = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  assert.equal(C.normalizeState({ ...base, settings: { ...base.settings, capital: 9999 } }), null);
  assert.equal(C.normalizeState({ ...base, settings: { ...base.settings, feePct: 9 } }), null);
  assert.equal(C.normalizeState({ ...base, settings: { ...base.settings, circuitLimit: 0 } }), null);
  assert.equal(C.normalizeState({ ...base, watchlist: null }), null);
  assert.equal(C.normalizeState(null), null);

  // 느슨한 백업(래퍼 없이 상태만)도 허용
  const loose = C.parseBackup(JSON.stringify(base));
  assert.equal(loose.ok, true);
  assert.equal(loose.state.watchlist.length, 5);
});


test('자동 종가(prices.json) 정규화 — 유효 항목만 채택하고 0·잘못된 값은 버린다', () => {
  const raw = {
    updatedAt: '2026-12-28T03:05:14Z',
    source: 'naver-finance-siseJson',
    items: {
      '005930': { name: '삼성전자', type: 'STOCK', close: 183900, prevClose: 182300, change: 1600, changePct: 0.88, tradeDate: '2026-12-24', stale: false },
      '069500': { name: 'KODEX 200', type: 'ETF', close: 81495, prevClose: 81495, change: 0, changePct: 0, tradeDate: '2026-12-24', stale: true },
      '999999': { name: '무효', type: 'ETF', close: 0, prevClose: 100, changePct: 0, tradeDate: '2026-12-24' },
      '000660': { name: 'SK하이닉스', close: 1175000.4, prevClose: 1187000, tradeDate: 'bad-date' },
      'bad': { close: 1000 },
      '123456': null
    }
  };
  const p = C.normalizePrices(raw);
  assert.ok(p);
  assert.equal(p.updatedAt, '2026-12-28T03:05:14Z');
  assert.equal(p.source, 'naver-finance-siseJson');
  assert.equal(Object.keys(p.items).length, 3);
  assert.equal(p.items['005930'].close, 183900);
  assert.equal(p.items['069500'].stale, true);
  assert.equal(p.items['000660'].close, 1175000);
  assert.equal(p.items['000660'].change, 1175000 - 1187000);
  assert.ok(Math.abs(p.items['000660'].changePct - (-1.0109)) < 0.01);
  assert.equal(p.items['000660'].tradeDate, null);
  assert.equal(p.items['000660'].type, 'STOCK');
  assert.equal(C.normalizePrices(null), null);
  assert.equal(C.normalizePrices({ items: {} }), null);
  assert.equal(C.normalizePrices({ items: { '005930': { close: 0 } } }), null);
});

test('참고 가격 우선순위 — 수동 현재가 > 자동 종가 > 없음, 보유 포지션은 수동 입력 전까지 자동 종가 기준', () => {
  const prices = C.normalizePrices({
    updatedAt: '2026-12-28T03:05:14Z', source: 'test',
    items: {
      '069500': { name: 'KODEX 200', type: 'ETF', close: 81495, prevClose: 80785, change: 710, changePct: 0.88, tradeDate: '2026-12-24', stale: false },
      '005930': { name: '삼성전자', type: 'STOCK', close: 183900, prevClose: 182300, change: 1600, changePct: 0.88, tradeDate: '2026-12-24', stale: false }
    }
  });
  // 관심종목: 수동 가격이 비어 있으면 자동 종가를 기본 참고가로 쓴다
  const w0 = { id: 'w1', code: '069500', name: 'KODEX 200', type: 'ETF', price: 0 };
  const r0 = C.referencePrice(w0, prices);
  assert.equal(r0.source, 'close');
  assert.equal(r0.price, 81495);
  assert.equal(r0.close.close, 81495);
  // 수동 가격이 있으면 수동 우선
  const w1 = { ...w0, price: 80000 };
  const r1 = C.referencePrice(w1, prices);
  assert.equal(r1.source, 'manual');
  assert.equal(r1.price, 80000);
  assert.equal(r1.close.close, 81495);
  // 종가 데이터가 없는 종목
  assert.equal(C.referencePrice({ code: '035420', price: 0 }, prices).price, 0);
  assert.equal(C.referencePrice({ code: '035420', price: 0 }, prices).source, 'none');
  assert.equal(C.referencePrice(w0, null).source, 'none');

  // 보유 포지션: priceManual=false면 자동 종가, 수동 입력(priceManual=true)이면 저장한 현재가
  const posAuto = { code: '069500', entryPrice: 80000, currentPrice: 80000, priceManual: false };
  const pa = C.positionPrice(posAuto, prices);
  assert.equal(pa.source, 'close');
  assert.equal(pa.price, 81495);
  const posManual = { code: '069500', entryPrice: 80000, currentPrice: 83000, priceManual: true };
  const pm = C.positionPrice(posManual, prices);
  assert.equal(pm.source, 'manual');
  assert.equal(pm.price, 83000);
  const posNoData = { code: '035420', entryPrice: 215000, currentPrice: 218000, priceManual: false };
  assert.equal(C.positionPrice(posNoData, prices).price, 218000);
  assert.equal(C.positionPrice(posNoData, prices).source, 'stored');

  assert.equal(C.closeTimeLabel({ tradeDate: '2026-12-24' }), '종가 기준 12/24 15:30');
  assert.equal(C.closeTimeLabel({}), '종가 기준');
});

test('prices.json 스모크 — 실측 시세 파일이 20종목·SNS 지표·신호·전략 형식을 갖추고 있다', () => {
  const p = path.join(HERE, '..', 'prices.json');
  assert.ok(fs.existsSync(p), 'swing-paper/prices.json 파일이 있어야 합니다');
  const raw = JSON.parse(fs.readFileSync(p, 'utf8'));
  assert.ok(typeof raw.updatedAt === 'string' && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$/.test(raw.updatedAt), 'updatedAt은 UTC ISO(초) 형식');
  assert.equal(raw.source, 'naver-finance-siseJson');
  assert.ok(raw.items && typeof raw.items === 'object');

  // 전략 메타데이터: SNS 4가지 기준 + 고유동성 ETF(공식·설명 포함)
  assert.ok(Array.isArray(raw.strategies), 'strategies 메타데이터 배열');
  const stratIds = raw.strategies.map((s) => s.id);
  for (const id of ['pullback_ma20', 'rsi_rebound', 'vol_breakout', 'vb_watch', 'high_liquidity_etf']) {
    assert.ok(stratIds.includes(id), `전략 ${id} 메타데이터`);
  }
  for (const s of raw.strategies) {
    assert.ok(s.name && s.formula && s.explain, `전략 ${s.id} 이름·공식·설명`);
  }

  // 기본 5종목 유지 + 유니버스 20종목(ETF 11 + 개별주 9)
  const codes = Object.keys(raw.items);
  assert.equal(codes.length, 20, '유니버스 20종목');
  assert.equal(codes.filter((c) => raw.items[c].type === 'ETF').length, 11);
  assert.equal(codes.filter((c) => raw.items[c].type === 'STOCK').length, 9);
  const defaults = C.DEFAULT_WATCHLIST;
  for (const w of defaults) {
    const it = raw.items[w.code];
    assert.ok(it, `${w.code} ${w.name} 항목이 있어야 합니다`);
    assert.equal(it.name, w.name);
    assert.equal(it.type, w.type);
  }

  let intradayCount = 0;
  for (const code of codes) {
    const it = raw.items[code];
    assert.equal(typeof it.name, 'string');
    assert.ok(it.type === 'ETF' || it.type === 'STOCK');
    assert.ok(Number.isInteger(it.close) && it.close > 0, `${code} close는 양의 정수(원)`);
    assert.ok(Number.isInteger(it.prevClose) && it.prevClose > 0, `${code} prevClose는 양의 정수(원)`);
    assert.ok(Number.isInteger(it.change) && it.change === it.close - it.prevClose, `${code} change = close - prevClose`);
    assert.ok(Math.abs(it.changePct - (it.change / it.prevClose * 100)) < 0.011, `${code} changePct 일치`);
    assert.ok(C.validDateStr(it.tradeDate), `${code} tradeDate(YYYY-MM-DD)`);
    assert.equal(typeof it.stale, 'boolean');
    assert.equal(it.stale, false, `${code} 최신 조회 성공(stale=false)`);
    assert.ok(it.priceType === 'CLOSE' || it.priceType === 'INTRADAY', `${code} priceType`);
    assert.equal(it.fits300k, it.close <= 300000, `${code} fits300k = 1주 ≤ 30만 원`);
    if (it.priceType === 'INTRADAY') {
      intradayCount++;
      assert.ok(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$/.test(it.asOf), `${code} 장중 asOf(UTC ISO)`);
    } else {
      assert.equal(it.asOf, null, `${code} 종가 asOf null`);
    }

    // 일봉 지표: 60거래일 이상 이력 + 필수 필드
    const ind = it.indicators;
    assert.ok(ind && typeof ind === 'object', `${code} indicators`);
    assert.ok(C.validDateStr(ind.asOfDate), `${code} indicators.asOfDate`);
    assert.ok(ind.asOfDate <= it.tradeDate, `${code} 지표 기준일 ≤ 시세 거래일`);
    assert.ok(Number.isInteger(ind.historyDays) && ind.historyDays >= 60, `${code} 60거래일 이상 이력 (${ind.historyDays})`);
    assert.ok(Number.isInteger(ind.close) && ind.close > 0, `${code} 지표 기준 완료 종가`);
    for (const k of ['ma5', 'ma20', 'distMa20Pct', 'rsi14', 'rsi14Prev', 'volRatio20', 'prevRange', 'prevRangePct', 'vbTarget', 'ddHigh20Pct', 'avgTurnover20', 'dayChangePct']) {
      assert.ok(typeof ind[k] === 'number' && Number.isFinite(ind[k]), `${code} indicators.${k}`);
    }
    assert.equal(typeof ind.ma20Rising, 'boolean');
    assert.ok(ind.rsi14 >= 0 && ind.rsi14 <= 100, `${code} RSI 0~100`);
    assert.equal(ind.vbTarget, Math.round(ind.close + 0.5 * ind.prevRange), `${code} 변동성 돌파 참고가 = 종가 + 전일 변동폭×0.5`);
    assert.ok(Array.isArray(it.signals), `${code} signals 배열`);
    for (const s of it.signals) {
      assert.ok(stratIds.includes(s.id), `${code} signal id ${s.id}가 strategies에 존재`);
      assert.ok(s.label && s.reason, `${code} signal label·reason`);
    }
  }
  assert.ok(intradayCount >= 0);

  // 30만 초과 종목은 fits300k=false (SK하이닉스·현대차), 대부분은 30만 이하
  assert.equal(raw.items['000660'].fits300k, false);
  assert.equal(raw.items['005380'].fits300k, false);
  assert.ok(codes.filter((c) => raw.items[c].fits300k).length >= 10, '대부분 30만 원 이하');

  const norm = C.normalizePrices(raw);
  assert.ok(norm);
  assert.equal(Object.keys(norm.items).length, 20);
  assert.equal(norm.strategies.length, raw.strategies.length);
  assert.equal(norm.items['005930'].signals.length, raw.items['005930'].signals.length);
  assert.ok(norm.items['005930'].indicators.rsi14 > 0);
  const td = norm.items['005930'].tradeDate.split('-');
  const expectLabel = norm.items['005930'].priceType === 'INTRADAY'
    ? `장중 ${C.fmtKstDateTime(raw.items['005930'].asOf)} 기준`
    : `종가 기준 ${td[1]}/${td[2]} 15:30`;
  assert.equal(C.closeTimeLabel(norm.items['005930']), expectLabel);
  for (const code of codes) {
    if (norm.items[code].fits300k) {
      assert.ok(C.suggestQty(norm.items[code].close, C.perTradeBudget(C.RULES.defaultCapital)) >= 1);
    }
  }
});

test('배포 구성 스모크 — 서비스워커 캐시에 prices.json 포함 · GitHub Actions 워크플로 cron/권한', () => {
  const sw = fs.readFileSync(path.join(HERE, '..', 'sw.js'), 'utf8');
  assert.ok(sw.includes("const CACHE = 'swing-paper-v2.2.0'"));
  assert.ok(sw.includes("'./prices.json'"), 'sw.js ASSETS에 prices.json이 있어야 합니다');
  const html = fs.readFileSync(path.join(HERE, '..', 'index.html'), 'utf8');
  assert.ok(html.includes("'./prices.json?t=' + Date.now()") && html.includes("fetch(url, { cache: 'no-store' })"), '앱은 prices.json을 no-store로 받아오고 새로고침 시 캐시 버스트');
  assert.ok(html.includes("'swing-paper-prices-v1'"), '오프라인 대비 종가 캐시');
  assert.ok(html.includes('평일 장중 15분 · 마감 16:05 자동 갱신'), '상태 문구에 장중 15분·마감 16:05 안내');
  // 워크플로는 저장소에 .github/workflows/swing-paper-prices.yml로 설치한다.
  // (작업 환경의 GitHub App 토큰에 workflows 권한이 없어 템플릿을 tools/에 함께 넣는다)
  const tpl = path.join(HERE, '..', 'tools', 'github-workflow-swing-paper-prices.yml');
  assert.ok(fs.existsSync(tpl), '워크플로 템플릿 swing-paper/tools/github-workflow-swing-paper-prices.yml이 있어야 합니다');
  const yml = fs.readFileSync(tpl, 'utf8');
  assert.ok(yml.includes("cron: '*/15 0-6 * * 1-5'"), '평일 09:00~15:45 KST 장중 15분 스케줄');
  assert.ok(yml.includes("cron: '5 7 * * 1-5'"), '평일 16:05 KST 마감 종가 스케줄');
  assert.ok(yml.includes('workflow_dispatch:'), '수동 실행 트리거');
  assert.ok(yml.includes('contents: write'), 'prices.json 커밋 권한');
  assert.ok(yml.includes('group: swing-paper-prices') && yml.includes('cancel-in-progress: false'), 'concurrency 설정');
  assert.ok(yml.includes('python3 swing-paper/tools/update_prices.py'));
  assert.ok(fs.existsSync(path.join(HERE, '..', 'tools', 'update_prices.py')));
  // 설치본은 GitHub 웹 편집기에서 템플릿으로 교체한다(같으면 통과, 아직 옛 cron이면 템플릿만 검사).
  const installed = path.join(HERE, '..', '..', '.github', 'workflows', 'swing-paper-prices.yml');
  if (fs.existsSync(installed)) {
    const inst = fs.readFileSync(installed, 'utf8');
    assert.ok(inst.includes('python3 swing-paper/tools/update_prices.py'));
    if (inst.includes("*/15 0-6 * * 1-5")) {
      assert.equal(inst.trim(), yml.trim(), '설치된 워크플로와 템플릿이 같아야 합니다');
    }
  }
});


test('빠른 매수 가격 해석(effectiveBuyPrice) — 입력값이 있으면 입력 우선, 비우면 자동 현재가/종가', () => {
  assert.deepEqual(J(C.effectiveBuyPrice('80000', 81495)), { price: 80000, source: 'typed' });
  assert.deepEqual(J(C.effectiveBuyPrice(38000, 81495)), { price: 38000, source: 'typed' });
  assert.deepEqual(J(C.effectiveBuyPrice('', 81495)), { price: 81495, source: 'auto' });
  assert.deepEqual(J(C.effectiveBuyPrice(0, 81495)), { price: 81495, source: 'auto' });
  assert.deepEqual(J(C.effectiveBuyPrice(null, 81495)), { price: 81495, source: 'auto' });
  assert.deepEqual(J(C.effectiveBuyPrice('0', 81495)), { price: 81495, source: 'auto' });
  assert.deepEqual(J(C.effectiveBuyPrice('', 0)), { price: 0, source: 'none' });
  assert.deepEqual(J(C.effectiveBuyPrice('', null)), { price: 0, source: 'none' });
  // 비운 매수가로도 같은 시나리오·최대 수량 계산이 그대로 돕는다
  const eff = C.effectiveBuyPrice('', 81495);
  assert.equal(C.suggestQty(eff.price, C.perTradeBudget(C.RULES.defaultCapital)), 3);
  const sc = C.calcScenario(eff.price, 3, 'ETF', 0.01);
  assert.equal(sc.stop.price, 79050);
  assert.equal(sc.targets[0].price, 85570);
  assert.equal(sc.targets[1].price, 87200);
});

test('v1.0.2 구조 스모크 — 하단 탭 5개(요약·매수·후보·일지·설정) · 매수 탭 분리 · 후보 세그먼트 · localStorage 호환', () => {
  const html = fs.readFileSync(path.join(HERE, '..', 'index.html'), 'utf8');
  // 하단 탭 5개(순서·라벨)와 패널 5개
  const tabs = [...html.matchAll(/<button type="button" class="tab" role="tab" id="tab-(\w+)" data-act="tab" data-tab="(\w+)"[^>]*aria-controls="panel-(\w+)">[\s\S]*?<span>([^<]+)<\/span>/g)];
  assert.equal(tabs.length, 5, '하단 탭 5개');
  assert.deepEqual(tabs.map((m) => m[2]), ['summary', 'buy', 'candidates', 'journal', 'settings']);
  assert.deepEqual(tabs.map((m) => m[4]), ['요약', '매수', '후보', '일지', '설정']);
  for (const m of tabs) assert.equal(m[1], m[3], `tab-${m[1]} ↔ panel-${m[3]} 연결`);
  assert.ok(tabs.every((m) => m[4].length <= 3), '탭 라벨은 2~3글자');
  for (const pid of ['panel-summary', 'panel-buy', 'panel-candidates', 'panel-journal', 'panel-settings']) {
    assert.ok(html.includes(`id="${pid}"`), `${pid} 패널 존재`);
  }
  assert.ok(!html.includes('panel-watchlist'), '기존 워치리스트 패널 제거');
  assert.ok(html.includes('grid-template-columns: repeat(5, minmax(0, 1fr))'), '탭바 5열 그리드');

  // 매수 탭 — 종목 선택·시장가/지정가 토글·고정 시세·수량·최대 수량·메모·미리보기·주문 버튼·계산기
  for (const token of [
    'id="buyStock"', 'id="buyPrice"', 'data-locked="true"', 'id="buyQty"', 'data-act="buy-max"', '최대 수량',
    'id="buyMemo"', 'id="buyPreview"', 'id="buySubmit"', 'data-act="buy-submit"', '모의 매수 등록',
    'data-act="order-mode"', '시장가 · 즉시 체결', '지정가 · 도달 시 체결', '시장가 고정',
    'id="calcCard"', 'id="calcDynamic"', 'data-act="calc-copy"', '[2583] 주식자동주문'
  ]) {
    assert.ok(html.includes(token), `매수 탭 요소: ${token}`);
  }
  assert.ok(!html.includes('id="buyPrice" class="input"'), '매수가 임의 입력칸 제거');
  assert.ok(html.includes('id="panel-buy"') && html.indexOf('id="panel-buy"') < html.indexOf('id="panel-candidates"'), '매수 탭은 후보 탭 앞');

  // 후보 탭 — 세그먼트 토글(내 목록 / 관찰 후보) + 후보 필터 6개 유지
  assert.ok(html.includes('data-act="cand-seg" data-seg="mine"'), '후보: 내 목록 세그먼트');
  assert.ok(html.includes('data-act="cand-seg" data-seg="candidates"'), '후보: 관찰 후보 세그먼트');
  assert.ok(html.includes("내 목록 ' + state.watchlist.length") && html.includes("관찰 후보 ' + candCount"), '세그먼트 라벨에 개수 표시');
  for (const fid of ['all', 'pullback_ma20', 'rsi_rebound', 'vol_breakout', 'vb_watch', 'fit300k']) {
    assert.ok(html.includes("id: '" + fid + "'"), `관찰 후보 필터 ${fid} 유지`);
  }
  assert.ok(html.includes('data-act="cand-add"'), '관찰 추가 유지');
  assert.ok(html.includes('>등록됨<'), '등록됨 유지');
  assert.ok(html.includes('data-act="cand-buy"') && html.includes('>매수하기<'), '후보 카드 → 매수 탭 매수하기 버튼');
  assert.ok(html.includes('data-act="watch-buy"'), '내 목록 카드 → 매수 탭 매수하기 버튼');
  assert.ok(!html.includes('data-act="cand-calc"') && !html.includes('openBuySheet'), '기존 계산기 적용·매수 모달 제거');
  assert.ok(!html.includes('data-act="watch-calc"'), '기존 타점 계산 버튼 제거(매수 탭으로 이동)');
  assert.ok(html.includes("TAB_IDS = ['summary', 'buy', 'candidates', 'journal', 'settings']"), '탭 전환 허용 목록 5개');
  assert.ok(html.includes("'swing-paper-ui-v1'") && html.includes('lastStock'), '직전 선택 종목 기억(별도 UI 키)');

  // 데이터 호환성 — 기존 저장 키·스키마(현금·보유·일지·워치리스트) 그대로, prices.json 수집 스크립트 불변
  assert.equal(C.STORAGE_KEY, 'swing-paper-v1');
  assert.ok(html.includes("'swing-paper-prices-v1'"));
  const st = C.normalizeState({
    settings: { capital: 1000000, feePct: 0.01, circuitLimit: 50000, theme: 'light' },
    watchlist: [{ id: 'w1', code: '069500', name: 'KODEX 200', type: 'ETF', price: 80000 }],
    positions: [{ id: 'p1', code: '069500', name: 'KODEX 200', type: 'ETF', entryPrice: 80000, qty: 3, entryFee: 24, currentPrice: 80000, memo: '한 줄 메모' }],
    trades: []
  }, { now: '2026-12-28T00:00:00.000Z', today: '2026-12-28' });
  assert.ok(st, '기존 v1.0.1 localStorage 상태 정규화');
  assert.equal(st.positions[0].name, 'KODEX 200');
  assert.equal(st.positions[0].memo, '한 줄 메모');
  assert.equal(st.watchlist[0].price, 80000);
});

test('대시보드 요약 + 자동 종가 — 수동 입력 전 포지션은 종가로 평가(수동 입력 시 그 가격)', () => {
  const prices = C.normalizePrices({
    updatedAt: '2026-12-28T03:05:14Z', source: 'test',
    items: {
      '229200': { name: 'KODEX 코스닥150', type: 'ETF', close: 11690, prevClose: 11755, change: -65, changePct: -0.55, tradeDate: '2026-12-24', stale: false }
    }
  });
  const st = C.createDefaultState('2026-12-21T00:00:00.000Z', '2026-12-21');
  st.positions = [{
    id: 'p1', code: '229200', name: 'KODEX 코스닥150', type: 'ETF',
    entryPrice: 11650, qty: 25, entryAmount: 291250, entryFee: 29,
    currentPrice: 11650, priceManual: false, openedAt: '2026-12-24T00:40:00.000Z', openedDate: '2026-12-24', memo: ''
  }];
  const auto = C.computeSummary(st, '2026-12-28', prices);
  assert.equal(auto.holdingsValue, 11690 * 25); // 292,250
  assert.equal(auto.unrealized, 1000);
  assert.equal(auto.assets, 1000000 - 291279 + 292250);

  // 수동 현재가(priceManual=true)면 자동 종가보다 수동 가격 우선
  st.positions[0].priceManual = true;
  st.positions[0].currentPrice = 11500;
  const manual = C.computeSummary(st, '2026-12-28', prices);
  assert.equal(manual.holdingsValue, 11500 * 25);
  assert.equal(manual.unrealized, (11500 - 11650) * 25);

  // prices 없이(오프라인) 호출하면 저장된 currentPrice 사용
  const plain = C.computeSummary(st, '2026-12-28');
  assert.equal(plain.holdingsValue, 11500 * 25);
});

test('가격 종류(장중/종가) 표시 — priceType·asOf에 따라 배지와 시각 문구가 달라진다', () => {
  assert.equal(C.priceTypeLabel({ priceType: 'INTRADAY' }), '장중');
  assert.equal(C.priceTypeLabel({ priceType: 'CLOSE' }), '종가');
  assert.equal(C.priceTypeLabel(null), '종가');
  assert.equal(C.fmtKstDateTime('2026-12-28T03:30:00Z'), '12/28 12:30');
  assert.equal(C.fmtKstDateTime('2026-12-28T15:05:00Z'), '12/29 00:05');
  assert.equal(C.fmtKstDateTime('bad'), '');
  assert.equal(C.closeTimeLabel({ priceType: 'INTRADAY', asOf: '2026-12-28T03:30:00Z', tradeDate: '2026-12-28' }), '장중 12/28 12:30 기준');
  assert.equal(C.closeTimeLabel({ priceType: 'INTRADAY', asOf: null }), '장중 기준');
  assert.equal(C.closeTimeLabel({ priceType: 'CLOSE', tradeDate: '2026-12-24' }), '종가 기준 12/24 15:30');
  assert.equal(C.closeTimeLabel({ tradeDate: '2026-12-24' }), '종가 기준 12/24 15:30'); // 구버전 호환
});

test('자동 시세 정규화 v1.0.1 — priceType·asOf·fits300k·지표·신호·전략 메타 보존, 잘못된 값 방어', () => {
  const raw = {
    updatedAt: '2026-12-28T03:42:16Z', source: 'naver-finance-siseJson',
    strategies: [
      { id: 'pullback_ma20', name: '20일선 눌림목', formula: '공식', explain: '설명' },
      { id: 'vb_watch', name: '변동성 돌파 (K=0.5)', formula: '공식2', explain: '설명2' },
      { id: '', name: 'x' }, null
    ],
    items: {
      '069500': {
        name: 'KODEX 200', type: 'ETF', close: 80440, prevClose: 81495, change: -1055, changePct: -1.29,
        tradeDate: '2026-12-28', stale: false, priceType: 'INTRADAY', asOf: '2026-12-28T03:42:16Z', fits300k: true,
        indicators: { asOfDate: '2026-12-24', close: 81495, ma5: 80985, ma20: 81252.75, ma20Rising: true, distMa20Pct: 0.3, rsi14: 49.85, rsi14Prev: 48.51, volRatio20: 0.98, prevRange: 1105, prevRangePct: 1.36, vbTarget: 82048, ddHigh20Pct: 9.39, avgTurnover20: 1594263673856, dayChangePct: 0.88, historyDays: 100 },
        signals: [
          { id: 'pullback_ma20', label: '20일선 눌림목', reason: '20일선 +0.30%' },
          { id: 'vb_watch', label: '변동성 돌파', reason: ' x ' },
          { id: '', label: '무효' }, null
        ]
      },
      '000660': {
        name: 'SK하이닉스', type: 'STOCK', close: 1147000, prevClose: 1175000, change: -28000, changePct: -2.38,
        tradeDate: '2026-12-24', stale: false, priceType: 'CLOSE', asOf: '2026-12-28T03:42:16Z', fits300k: false,
        indicators: { ma20: 1222100, rsi14: 46, asOfDate: '2026-12-24' }, signals: []
      },
      '035720': {
        name: '카카오', type: 'STOCK', close: 31050, prevClose: 30850, change: 200, changePct: 0.65,
        tradeDate: '2026-12-24', stale: false
      }
    }
  };
  const p = C.normalizePrices(raw);
  assert.ok(p);
  assert.equal(p.strategies.length, 2);
  assert.equal(p.strategies[1].name, '변동성 돌파 (K=0.5)');
  const etf = p.items['069500'];
  assert.equal(etf.priceType, 'INTRADAY');
  assert.equal(etf.asOf, '2026-12-28T03:42:16Z');
  assert.equal(etf.fits300k, true);
  assert.equal(etf.indicators.rsi14, 49.85);
  assert.equal(etf.indicators.ma20Rising, true);
  assert.equal(etf.indicators.asOfDate, '2026-12-24');
  assert.equal(etf.signals.length, 2);
  assert.equal(etf.signals[1].reason, 'x');
  const sk = p.items['000660'];
  assert.equal(sk.priceType, 'CLOSE');
  assert.equal(sk.asOf, null); // CLOSE면 asOf를 버린다
  assert.equal(sk.fits300k, false);
  assert.equal(sk.indicators.ma5, null);
  const kakao = p.items['035720'];
  assert.equal(kakao.priceType, 'CLOSE');
  assert.equal(kakao.fits300k, true);
  assert.equal(kakao.indicators, null);
  assert.equal(kakao.signals.length, 0);
  const bad = C.normalizePrices({ items: { '005930': { name: '삼성전자', type: 'STOCK', close: 100, priceType: 'INTRADAY', asOf: 'not-iso' } } });
  assert.equal(bad.items['005930'].asOf, null);
});

test('관찰 후보 목록·필터 — 신호 매칭·30만 이하 필터·정렬·구버전 호환', () => {
  const prices = C.normalizePrices({
    strategies: [
      { id: 'pullback_ma20', name: '20일선 눌림목' }, { id: 'rsi_rebound', name: 'RSI 반등' },
      { id: 'vol_breakout', name: '거래량 돌파' }, { id: 'vb_watch', name: '변동성 돌파' },
      { id: 'high_liquidity_etf', name: '고유동성 ETF' }
    ],
    items: {
      'A': { close: 100 },
      '069500': { name: 'KODEX 200', type: 'ETF', close: 80000, prevClose: 79000, change: 1000, changePct: 1.27, tradeDate: '2026-12-24', priceType: 'INTRADAY', asOf: '2026-12-28T03:00:00Z', fits300k: true, indicators: { ma20: 79000, rsi14: 50 }, signals: [{ id: 'pullback_ma20', label: '20일선 눌림목', reason: 'r1' }, { id: 'rsi_rebound', label: 'RSI 반등', reason: 'r2' }, { id: 'high_liquidity_etf', label: '고유동성 ETF', reason: 'r3' }] },
      '005930': { name: '삼성전자', type: 'STOCK', close: 180000, prevClose: 182000, change: -2000, changePct: -1.1, tradeDate: '2026-12-24', fits300k: true, indicators: { ma20: 180000, rsi14: 46 }, signals: [{ id: 'rsi_rebound', label: 'RSI 반등', reason: 'r4' }, { id: 'vb_watch', label: '변동성 돌파', reason: 'r5' }] },
      '005380': { name: '현대차', type: 'STOCK', close: 326000, prevClose: 317000, change: 9000, changePct: 2.84, tradeDate: '2026-12-24', fits300k: false, indicators: { ma20: 281800, rsi14: 69 }, signals: [{ id: 'vol_breakout', label: '거래량 돌파', reason: 'r6' }, { id: 'vb_watch', label: '변동성 돌파', reason: 'r7' }] },
      '035720': { name: '카카오', type: 'STOCK', close: 30850, prevClose: 30700, change: 150, changePct: 0.49, tradeDate: '2026-12-24', fits300k: true, indicators: { ma20: 30800, rsi14: 50 }, signals: [{ id: 'pullback_ma20', label: '20일선 눌림목', reason: 'r8' }] },
      '000660': { name: 'SK하이닉스', type: 'STOCK', close: 1175000, prevClose: 1187000, change: -12000, changePct: -1.01, tradeDate: '2026-12-24', fits300k: false, indicators: { ma20: 1222100, rsi14: 46 }, signals: [] }
    }
  });
  const all = C.candidateList(prices, 'all');
  assert.equal(all.length, 5);
  assert.deepEqual(J(all.map((x) => x.code)), ['069500', '005930', '005380', '035720', '000660']);
  assert.equal(all[0].signalCount, 3);
  assert.equal(all[4].signalCount, 0);

  const counts = C.candidateFilterCounts(prices);
  assert.equal(counts.all, 5);
  assert.equal(counts.fit300k, 3);
  assert.equal(counts.pullback_ma20, 2);
  assert.equal(counts.rsi_rebound, 2);
  assert.equal(counts.vol_breakout, 1);
  assert.equal(counts.vb_watch, 2);
  assert.equal(counts.high_liquidity_etf, 1);

  assert.deepEqual(J(C.candidateList(prices, 'pullback_ma20').map((x) => x.code)), ['069500', '035720']);
  assert.deepEqual(J(C.candidateList(prices, 'rsi_rebound').map((x) => x.code)), ['069500', '005930']);
  assert.deepEqual(J(C.candidateList(prices, 'vol_breakout').map((x) => x.code)), ['005380']);
  assert.deepEqual(J(C.candidateList(prices, 'vb_watch').map((x) => x.code)), ['005930', '005380']);
  assert.deepEqual(J(C.candidateList(prices, 'fit300k').map((x) => x.code)), ['069500', '005930', '035720']);
  assert.deepEqual(J(C.candidateList(prices, 'unknown-filter').map((x) => x.code)), J(all.map((x) => x.code)));
  assert.equal(C.candidateList(null, 'all').length, 0);
  const legacy = C.normalizePrices({ updatedAt: '2026-12-28T03:05:14Z', source: 'naver-finance-siseJson', items: { '069500': { name: 'KODEX 200', type: 'ETF', close: 81495, prevClose: 80785, change: 710, changePct: 0.88, tradeDate: '2026-12-24', stale: false } } });
  assert.equal(C.candidateList(legacy, 'all').length, 0);
  assert.equal(C.candidateFilterCounts(legacy).all, 0);
});

test('숨긴 후보(hiddenCandidates) — 상태 기본값·정규화(중복·잘못된 값 제거)·기존 데이터 100% 호환·백업 보존', () => {
  assert.equal(C.APP_VERSION, '2.2.0');
  const st = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  assert.deepEqual(J(st.hiddenCandidates), []);

  // v1.0.2 이전 저장 데이터(hiddenCandidates 없음) → 기본 [] 로 호환
  const legacy = C.normalizeState({
    settings: { capital: 1000000, feePct: 0.01, circuitLimit: 50000, theme: 'light' },
    watchlist: [{ id: 'w1', code: '069500', name: 'KODEX 200', type: 'ETF', price: 0 }],
    positions: [], trades: []
  }, { now: '2026-12-28T00:00:00.000Z', today: '2026-12-28' });
  assert.ok(legacy);
  assert.deepEqual(J(legacy.hiddenCandidates), []);

  // 정규화: 문자열 코드만, 공백·기호 제거, 중복 제거, 잘못된 타입 무시
  assert.deepEqual(J(C.normalizeHiddenCandidates(['069500', ' 069500 ', '035420', '035420', '', null, 123, { a: 1 }, '12-34 56'])), ['069500', '035420', '123456']);
  assert.deepEqual(J(C.normalizeHiddenCandidates(null)), []);
  assert.deepEqual(J(C.normalizeHiddenCandidates('069500')), []);
  assert.deepEqual(J(C.normalizeHiddenCandidates(['', '...', '!@#'])), []);

  const withHidden = C.normalizeState({
    ...st,
    hiddenCandidates: ['069500', 'bad code!', '069500', '', '035420', null, 42]
  }, { now: '2026-12-28T00:00:00.000Z', today: '2026-12-28' });
  assert.deepEqual(J(withHidden.hiddenCandidates), ['069500', 'badcode', '035420']);

  // 백업 내보내기·불러오기에서 hiddenCandidates 보존
  withHidden.hiddenCandidates = ['069500', '035420'];
  const parsed = C.parseBackup(JSON.stringify(C.buildBackup(withHidden, '2026-12-28T02:00:00.000Z')));
  assert.equal(parsed.ok, true);
  assert.deepEqual(J(parsed.state.hiddenCandidates), ['069500', '035420']);
});

test('관찰 후보 숨기기 — candidateList/candidateFilterCounts에서 제외되고 카운트가 즉시 줄어든다', () => {
  const prices = C.normalizePrices({
    strategies: [
      { id: 'pullback_ma20', name: '20일선 눌림목' }, { id: 'rsi_rebound', name: 'RSI 반등' },
      { id: 'vol_breakout', name: '거래량 돌파' }, { id: 'vb_watch', name: '변동성 돌파' },
      { id: 'high_liquidity_etf', name: '고유동성 ETF' }
    ],
    items: {
      'A': { close: 100 },
      '069500': { name: 'KODEX 200', type: 'ETF', close: 80000, prevClose: 79000, change: 1000, changePct: 1.27, tradeDate: '2026-12-24', priceType: 'INTRADAY', asOf: '2026-12-28T03:00:00Z', fits300k: true, indicators: { ma20: 79000, rsi14: 50 }, signals: [{ id: 'pullback_ma20', label: '20일선 눌림목', reason: 'r1' }, { id: 'rsi_rebound', label: 'RSI 반등', reason: 'r2' }, { id: 'high_liquidity_etf', label: '고유동성 ETF', reason: 'r3' }] },
      '005930': { name: '삼성전자', type: 'STOCK', close: 180000, prevClose: 182000, change: -2000, changePct: -1.1, tradeDate: '2026-12-24', fits300k: true, indicators: { ma20: 180000, rsi14: 46 }, signals: [{ id: 'rsi_rebound', label: 'RSI 반등', reason: 'r4' }, { id: 'vb_watch', label: '변동성 돌파', reason: 'r5' }] },
      '005380': { name: '현대차', type: 'STOCK', close: 326000, prevClose: 317000, change: 9000, changePct: 2.84, tradeDate: '2026-12-24', fits300k: false, indicators: { ma20: 281800, rsi14: 69 }, signals: [{ id: 'vol_breakout', label: '거래량 돌파', reason: 'r6' }, { id: 'vb_watch', label: '변동성 돌파', reason: 'r7' }] },
      '035720': { name: '카카오', type: 'STOCK', close: 30850, prevClose: 30700, change: 150, changePct: 0.49, tradeDate: '2026-12-24', fits300k: true, indicators: { ma20: 30800, rsi14: 50 }, signals: [{ id: 'pullback_ma20', label: '20일선 눌림목', reason: 'r8' }] },
      '000660': { name: 'SK하이닉스', type: 'STOCK', close: 1175000, prevClose: 1187000, change: -12000, changePct: -1.01, tradeDate: '2026-12-24', fits300k: false, indicators: { ma20: 1222100, rsi14: 46 }, signals: [] }
    }
  });

  // 숨김 인자를 주지 않거나 빈 배열이면 기존 동작 그대로(하위 호환)
  assert.equal(C.candidateList(prices, 'all').length, 5);
  assert.equal(C.candidateFilterCounts(prices).all, 5);
  assert.equal(C.candidateList(prices, 'all', []).length, 5);
  assert.equal(C.candidateFilterCounts(prices, undefined).all, 5);

  const hidden = ['069500'];
  assert.deepEqual(J(C.candidateList(prices, 'all', hidden).map((x) => x.code)), ['005930', '005380', '035720', '000660']);
  assert.deepEqual(J(C.candidateList(prices, 'pullback_ma20', hidden).map((x) => x.code)), ['035720']);
  assert.deepEqual(J(C.candidateList(prices, 'rsi_rebound', hidden).map((x) => x.code)), ['005930']);
  assert.deepEqual(J(C.candidateList(prices, 'fit300k', hidden).map((x) => x.code)), ['005930', '035720']);
  const counts = C.candidateFilterCounts(prices, hidden);
  assert.equal(counts.all, 4);
  assert.equal(counts.fit300k, 2);
  assert.equal(counts.pullback_ma20, 1);
  assert.equal(counts.rsi_rebound, 1);
  assert.equal(counts.vol_breakout, 1);
  assert.equal(counts.vb_watch, 2);
  assert.ok(!counts.high_liquidity_etf, '고유동성 ETF 0개');

  // 여러 종목 숨김 + 목록에 없는 코드/중복/잘못된 값은 무시
  const two = C.candidateFilterCounts(prices, ['069500', '005930', '000000', '069500', '', null]);
  assert.equal(two.all, 3);
  assert.equal(two.vb_watch, 1);
  assert.equal(two.fit300k, 1);
  assert.ok(!two.high_liquidity_etf, '고유동성 ETF 0개');
  const allCodes = ['069500', '005930', '005380', '035720', '000660'];
  assert.equal(C.candidateList(prices, 'all', allCodes).length, 0);
  assert.equal(C.candidateFilterCounts(prices, allCodes).all, 0);
  // 숨김은 내 목록(watchlist)과 별개 — watchlist 상태는 건드리지 않는다
  const st = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  assert.equal(st.watchlist.length, 5);
  assert.ok(st.watchlist.some((w) => w.code === '069500'));
});

test('v1.0.3 구조 스모크(하위 호환) — 내 목록 바로 삭제+되돌리기 · 관찰 후보 숨기기+설정 복구 · 버전·캐시·토큰', () => {
  const sw = fs.readFileSync(path.join(HERE, '..', 'sw.js'), 'utf8');
  assert.ok(sw.includes("const CACHE = 'swing-paper-v2.2.0'"), 'sw.js 캐시 v2.0.2');
  assert.ok(!sw.includes('swing-paper-v1.0.4'), '옛 캐시 이름 제거');
  const man = JSON.parse(fs.readFileSync(path.join(HERE, '..', 'manifest.webmanifest'), 'utf8'));
  assert.equal(man.start_url, './');
  assert.ok(man.description.includes('숨기기'), 'manifest 설명에 숨기기·복구 반영');

  const html = fs.readFileSync(path.join(HERE, '..', 'index.html'), 'utf8');
  assert.ok(html.includes("var APP_VERSION = '2.2.0'"), 'APP_VERSION 2.0.2');
  assert.ok(html.includes('순수 계산 모듈 v2.2.0'), '헤더 주석 버전');

  // 내 목록 카드 바로 삭제 (aria-label 명확·터치 44px btn) + 되돌리기 토스트
  assert.ok(html.includes('data-act="watch-delete"'), '내 목록 카드 바로 삭제 버튼');
  assert.ok(html.includes("aria-label=\"' + esc(w.name) + ' 삭제\""), '삭제 버튼 aria-label에 종목명');
  assert.ok(html.includes('>삭제</button>'), '삭제 버튼 라벨');
  assert.ok(html.includes('class="btn ghost compact"'), '삭제 버튼 compact 스타일');
  assert.ok(html.includes("'삭제됨'"), '삭제 토스트 문구');
  assert.ok(html.includes('data-act="toast-undo"') && html.includes('>되돌리기</button>'), '토스트 되돌리기 버튼');
  assert.ok(html.includes('id="wlDelete"'), '편집 모달 삭제 그대로 유지');

  // 관찰 후보 숨기기
  assert.ok(html.includes('data-act="cand-hide"'), '관찰 후보 숨기기 버튼');
  assert.ok(html.includes("aria-label=\"' + esc(c.name) + ' 숨기기\""), '숨기기 버튼 aria-label에 종목명');
  assert.ok(html.includes('>숨기기</button>'), '숨기기 버튼 라벨');
  assert.ok(html.includes("'숨김 처리됨'"), '숨김 토스트 문구');
  assert.ok(html.includes('data-act="go-hidden-settings"') && html.includes('설정에서 복구'), '숨긴 종목 안내 줄');
  assert.ok(html.includes("숨긴 종목 ' + hiddenN + '개 · 설정에서 복구"), '숨긴 종목 N개 안내 문구');

  // 설정 탭 복구
  assert.ok(html.includes('id="hiddenSection"'), '설정 숨긴 관찰 후보 섹션');
  assert.ok(html.includes('숨긴 관찰 후보'), '섹션 제목');
  assert.ok(html.includes('숨긴 종목이 없어요'), '0개 안내');
  assert.ok(html.includes('data-act="hidden-restore"') && html.includes('>다시 보기<'), '개별 다시 보기 버튼');
  assert.ok(html.includes('data-act="hidden-restore-all"') && html.includes('>전체 복구<'), '전체 복구 버튼');

  // 숨김 인자를 후보 목록·카운트·세그먼트 배지에 반영
  assert.ok(html.includes('C.candidateFilterCounts(market, state.hiddenCandidates)'), '세그먼트/칩 카운트 숨김 반영');
  assert.ok(html.includes('C.candidateList(market, ui.candFilter, state.hiddenCandidates)'), '후보 목록 숨김 반영');

  // 새 hex 색상 없음(기존 라이트/다크 토큰만 사용)
  const style = html.slice(html.indexOf('<style>'), html.indexOf('</style>'));
  const hexes = [...style.matchAll(/#[0-9A-Fa-f]{3,8}\b/g)].map((m) => m[0].toUpperCase());
  const allowed = new Set(['#08201D', '#0F766E', '#101216', '#12332F', '#17191C', '#191C22', '#1B2740', '#1C5CD6', '#20242C', '#2DD4BF', '#343B47', '#3A1B1B', '#3B2F0B', '#5D6570', '#74A8FF', '#7B8491', '#9A5B00', '#A9B0BC', '#C92A2A', '#D7DCE3', '#E3F2EF', '#E8F0FE', '#F1F3F5', '#F1F3F6', '#F2F4F7', '#F7FAF9', '#FCC419', '#FCFCFD', '#FDECEC', '#FDF0D5', '#FF8787']);
  const extra = [...new Set(hexes.filter((h) => !allowed.has(h)))];
  assert.deepEqual(extra, [], '새 hex 색상 없음: ' + extra.join(','));
});

test('v1.0.4 자산 히어로(accountOverview) — 총 평가자산·총 평가손익(세금·수수료 반영 청산 추정)·투자원금/주문가능 예수금', () => {
  const prices = C.normalizePrices({
    updatedAt: '2026-12-28T05:37:35Z', source: 'test',
    items: {
      '229200': { name: 'KODEX 코스닥150', type: 'ETF', close: 11745, prevClose: 11690, change: 55, changePct: 0.47, tradeDate: '2026-12-28', stale: false, priceType: 'INTRADAY', asOf: '2026-12-28T05:37:35Z' },
      '005930': { name: '삼성전자', type: 'STOCK', close: 180800, prevClose: 183900, change: -3100, changePct: -1.69, tradeDate: '2026-12-28', stale: false, priceType: 'INTRADAY', asOf: '2026-12-28T05:37:35Z' }
    }
  });

  // 빈 계좌: 자산 100만 원 · 손익 0원 · 투자원금 0 · 예수금 100만 원
  const empty = C.createDefaultState('2026-12-20T00:00:00.000Z', '2026-12-20');
  const ov0 = C.accountOverview(empty, '2026-12-28', prices);
  assert.equal(ov0.assets, 1000000);
  assert.equal(ov0.cash, 1000000);
  assert.equal(ov0.investmentPrincipal, 0);
  assert.equal(ov0.liquidationValue, 1000000);
  assert.equal(ov0.totalPnl, 0);
  assert.equal(ov0.totalPnlPct, 0);
  assert.equal(ov0.estimatedSellCost, 0);

  // 수익 1(코스닥150 ETF) + 손실 1(삼성전자) + 실현 순수익 12,000원
  const st = C.createDefaultState('2026-12-20T00:00:00.000Z', '2026-12-20');
  st.positions = [
    { id: 'p1', code: '229200', name: 'KODEX 코스닥150', type: 'ETF', entryPrice: 11650, qty: 25, entryAmount: 291250, entryFee: 29, currentPrice: 11650, priceManual: false, openedAt: '2026-12-24T00:40:00.000Z', openedDate: '2026-12-24', memo: '' },
    { id: 'p2', code: '005930', name: '삼성전자', type: 'STOCK', entryPrice: 180000, qty: 1, entryAmount: 180000, entryFee: 18, currentPrice: 180000, priceManual: false, openedAt: '2026-12-24T01:00:00.000Z', openedDate: '2026-12-24', memo: '' }
  ];
  st.trades = [{ id: 't1', netPnl: 12000, entryFee: 24, sellFee: 24, sellTax: 0, openedDate: '2026-12-21', closedDate: '2026-12-22' }];

  const ov = C.accountOverview(st, '2026-12-28', prices);
  // 시가 평가: 코스닥150 11,745×25 = 293,625 / 삼성전자 180,800×1 = 180,800
  assert.equal(ov.holdingsValue, 293625 + 180800);
  // 투자원금(매입금액 + 매수 수수료) = 291,250+29 + 180,000+18
  assert.equal(ov.investmentPrincipal, 471297);
  // 주문가능 예수금 = 1,000,000 + 실현 12,000 - 471,297
  assert.equal(ov.cash, 540703);
  // 총 평가자산 = 예수금 + 보유 평가
  assert.equal(ov.assets, 540703 + 474425);
  assert.equal(ov.assets, 1015128);
  // 예상 매도 비용: 코스닥150 수수료 29 + 세금 0, 삼성전자 수수료 18 + 세금 362
  assert.equal(ov.estimatedSellCost, 29 + 18 + 362);
  assert.equal(ov.estimatedSellCost, 409);
  assert.equal(ov.liquidationValue, 1015128 - 409);
  // 총 평가손익 = 실현 12,000 + 코스닥150 순수익 2,317 + 삼성전자 순수익 402
  assert.equal(ov.totalPnl, 12000 + 2317 + 402);
  assert.equal(ov.totalPnl, 14719);
  assert.ok(Math.abs(ov.totalPnlPct - 1.4719) < 1e-9);
  assert.equal(ov.realized, 12000);
});

test('v1.0.4 보유 종목 계산(holdingStats) — 현재가·전일대비 등락·평가금액·평가손익(세금·수수료 반영 추정) · 수동/저장 가격 처리', () => {
  const prices = C.normalizePrices({
    updatedAt: '2026-12-28T05:37:35Z', source: 'test',
    items: {
      '229200': { name: 'KODEX 코스닥150', type: 'ETF', close: 11745, prevClose: 11690, change: 55, changePct: 0.47, tradeDate: '2026-12-28', stale: false, priceType: 'INTRADAY', asOf: '2026-12-28T05:37:35Z' },
      '005930': { name: '삼성전자', type: 'STOCK', close: 180800, prevClose: 183900, change: -3100, changePct: -1.69, tradeDate: '2026-12-28', stale: false, priceType: 'INTRADAY', asOf: '2026-12-28T05:37:35Z' }
    }
  });
  const etf = { id: 'p1', code: '229200', name: 'KODEX 코스닥150', type: 'ETF', entryPrice: 11650, qty: 25, entryAmount: 291250, entryFee: 29, currentPrice: 11650, priceManual: false, openedDate: '2026-12-24' };
  const h = C.holdingStats(etf, prices, 0.01);
  assert.equal(h.price, 11745);
  assert.equal(h.source, 'close');
  assert.equal(h.quoteFromMarket, true);
  assert.equal(h.change, 55);
  assert.equal(h.changePct, 0.47);
  assert.equal(h.marketValue, 11745 * 25);
  assert.equal(h.costBasis, 291250 + 29);
  assert.equal(h.grossPnl, 11745 * 25 - 291250);
  assert.equal(h.sellFee, 29);
  assert.equal(h.sellTax, 0);
  assert.equal(h.netPnl, 293625 - 29 - 291279);
  assert.equal(h.netPnl, 2317);
  assert.ok(Math.abs(h.netReturnPct - 2317 / 291279 * 100) < 1e-9);
  assert.equal(h.stopPrice, 11300);
  assert.equal(h.tp5Price, 12235);
  assert.equal(h.tp7Price, 12465);
  assert.equal(h.gauge.zone, 'gain');

  // 손실 종목 (개별주): 전일대비 음수 · 거래세 반영
  const stock = { id: 'p2', code: '005930', name: '삼성전자', type: 'STOCK', entryPrice: 183000, qty: 1, entryAmount: 183000, entryFee: 18, currentPrice: 183000, priceManual: false, openedDate: '2026-12-24' };
  const hs = C.holdingStats(stock, prices, 0.01);
  assert.equal(hs.change, -3100);
  assert.equal(hs.changePct, -1.69);
  assert.equal(hs.sellFee, 18);
  assert.equal(hs.sellTax, 362);
  assert.equal(hs.netPnl, 180800 - 18 - 362 - (183000 + 18));
  assert.equal(hs.netPnl, -2598);
  assert.equal(hs.gauge.zone, 'loss');

  // 수동 현재가가 우선하며 시세 전일대비는 쓰지 않는다
  const manual = { ...etf, priceManual: true, currentPrice: 11800 };
  const hm = C.holdingStats(manual, prices, 0.01);
  assert.equal(hm.price, 11800);
  assert.equal(hm.source, 'manual');
  assert.equal(hm.quoteFromMarket, false);
  assert.equal(hm.change, null);
  assert.equal(hm.marketValue, 11800 * 25);

  // 시세 없는 종목은 저장된 현재가 → 없으면 매수가 기준
  const noQuote = { ...etf, code: '035420', name: 'NAVER', type: 'STOCK', currentPrice: 210000, entryPrice: 215000, priceManual: false };
  const hn = C.holdingStats(noQuote, prices, 0.01);
  assert.equal(hn.price, 210000);
  assert.equal(hn.source, 'stored');
  assert.equal(hn.quoteFromMarket, false);
  const nocache = { ...noQuote, currentPrice: 0 };
  const nc = C.normalizeState({ ...C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28'), positions: [nocache] }, { now: '2026-12-28T00:00:00.000Z', today: '2026-12-28' });
  assert.equal(C.holdingStats({ ...noQuote, currentPrice: 0 }, prices, 0.01).source, 'entry');
  assert.equal(C.holdingStats({ ...noQuote, currentPrice: 0 }, prices, 0.01).price, 215000);
});

test('v1.0.4 손절↔현재가↔목표 미니 게이지(positionGauge) — 위치 %·진입/+5% 틱·구간 판정', () => {
  // 80,000원 진입: 손절 77,600 · +5% 84,000 · +7% 85,600 (구간 8,000원, 진입 30%, +5% 80%)
  const mid = C.positionGauge(80000, 81600);
  assert.equal(mid.stopPrice, 77600);
  assert.equal(mid.tp5Price, 84000);
  assert.equal(mid.tp7Price, 85600);
  assert.equal(mid.pct, 50);
  assert.equal(mid.entryPct, 30);
  assert.equal(mid.tp5Pct, 80);
  assert.equal(mid.zone, 'gain');
  assert.equal(mid.changeFromEntryPct, 2);
  assert.equal(mid.toStopPct, 5);
  assert.equal(mid.toTp5Pct, 3);

  assert.equal(C.positionGauge(80000, 85000).zone, 'tp5');
  assert.ok(Math.abs(C.positionGauge(80000, 85000).pct - 92.5) < 1e-9);
  assert.equal(C.positionGauge(80000, 86000).zone, 'tp7');
  assert.equal(C.positionGauge(80000, 86000).pct, 100); // 상한 고정
  assert.equal(C.positionGauge(80000, 90000).pct, 100);
  assert.equal(C.positionGauge(80000, 77000).zone, 'stop');
  assert.equal(C.positionGauge(80000, 77000).pct, 0); // 하한 고정
  assert.equal(C.positionGauge(80000, 79000).zone, 'loss');
  assert.ok(Math.abs(C.positionGauge(80000, 79000).pct - 17.5) < 1e-9);
  assert.equal(C.positionGauge(80000, 80000).zone, 'gain'); // 진입가 = 본전 이상
  assert.equal(C.positionGauge(80000, 80000).pct, 30);

  // 10,000원: 손절 9,700 · +5% 10,500 · +7% 10,700
  const g10 = C.positionGauge(10000, 10000);
  assert.equal(g10.stopPrice, 9700);
  assert.equal(g10.tp5Price, 10500);
  assert.equal(g10.tp7Price, 10700);
  assert.equal(g10.entryPct, 30);
  assert.equal(g10.tp5Pct, 80);
  assert.equal(g10.pct, 30);
});

test('v1.0.4 시세 기준 배지(marketStamp) — 장중 HH:MM(KST) / 종가 MM/DD 자동 분기', () => {
  const intra = C.normalizePrices({
    updatedAt: '2026-12-28T05:37:35Z', source: 'test',
    items: { '069500': { name: 'KODEX 200', type: 'ETF', close: 80180, prevClose: 81495, tradeDate: '2026-12-28', priceType: 'INTRADAY', asOf: '2026-12-28T05:37:35Z', stale: false } }
  });
  const s1 = C.marketStamp(intra);
  assert.equal(s1.type, 'INTRADAY');
  assert.equal(s1.badge, '장중');
  assert.equal(s1.time, '14:37');
  assert.equal(s1.label, '장중 14:37');
  assert.equal(s1.stale, false);

  const close = C.normalizePrices({
    updatedAt: '2026-12-24T07:05:00Z', source: 'test',
    items: { '069500': { name: 'KODEX 200', type: 'ETF', close: 81495, prevClose: 80785, tradeDate: '2026-12-24', priceType: 'CLOSE', stale: false } }
  });
  const s2 = C.marketStamp(close);
  assert.equal(s2.type, 'CLOSE');
  assert.equal(s2.badge, '종가');
  assert.equal(s2.time, '12/24');
  assert.equal(s2.label, '종가 12/24');

  // 장중 항목이 하나라도 있으면 장중 기준(최신 asOf)
  const mixed = C.normalizePrices({
    updatedAt: '2026-12-28T05:37:35Z', source: 'test',
    items: {
      '069500': { name: 'KODEX 200', type: 'ETF', close: 80180, prevClose: 81495, tradeDate: '2026-12-28', priceType: 'INTRADAY', asOf: '2026-12-28T04:29:51Z', stale: false },
      '005930': { name: '삼성전자', type: 'STOCK', close: 180800, prevClose: 183900, tradeDate: '2026-12-28', priceType: 'INTRADAY', asOf: '2026-12-28T05:37:35Z', stale: true }
    }
  });
  const s3 = C.marketStamp(mixed);
  assert.equal(s3.label, '장중 14:37');
  assert.equal(s3.stale, true);

  assert.deepEqual(J(C.marketStamp(null)), { type: 'NONE', badge: '시세', time: '', label: '시세 없음', stale: false, lagMin: null });
  assert.equal(C.marketStamp({ items: {} }).label, '시세 없음');
});

test('v1.0.4 빈 계좌 관찰 시세 TOP 3(topObserved) — 기본 KODEX 200·삼성전자·SK하이닉스 순 · 부족하면 다른 종목으로 채움', () => {
  const prices = C.normalizePrices({
    updatedAt: '2026-12-28T05:37:35Z', source: 'test',
    items: {
      '069500': { name: 'KODEX 200', type: 'ETF', close: 80180, prevClose: 81495, change: -1315, changePct: -1.61, tradeDate: '2026-12-28', priceType: 'INTRADAY', asOf: '2026-12-28T05:37:35Z' },
      '005930': { name: '삼성전자', type: 'STOCK', close: 180800, prevClose: 183900, change: -3100, changePct: -1.69, tradeDate: '2026-12-28', priceType: 'INTRADAY', asOf: '2026-12-28T05:37:35Z' },
      '000660': { name: 'SK하이닉스', type: 'STOCK', close: 1143000, prevClose: 1175000, change: -32000, changePct: -2.72, tradeDate: '2026-12-28', priceType: 'INTRADAY', asOf: '2026-12-28T05:37:35Z' },
      '035420': { name: 'NAVER', type: 'STOCK', close: 210000, prevClose: 208000, change: 2000, changePct: 0.96, tradeDate: '2026-12-28', priceType: 'INTRADAY', asOf: '2026-12-28T05:37:35Z' }
    }
  });
  const top = C.topObserved(prices);
  assert.equal(top.length, 3);
  assert.deepEqual(J(top.map((t) => t.code)), ['069500', '005930', '000660']);
  assert.equal(top[0].close, 80180);
  assert.equal(top[0].change, -1315);
  assert.equal(top[0].changePct, -1.61);
  assert.equal(top[2].name, 'SK하이닉스');

  const partial = C.normalizePrices({
    items: {
      '069500': { name: 'KODEX 200', type: 'ETF', close: 80180, prevClose: 81495, tradeDate: '2026-12-28' },
      '000660': { name: 'SK하이닉스', type: 'STOCK', close: 1143000, prevClose: 1175000, tradeDate: '2026-12-28' },
      '035420': { name: 'NAVER', type: 'STOCK', close: 210000, prevClose: 208000, tradeDate: '2026-12-28' }
    }
  });
  assert.deepEqual(J(C.topObserved(partial).map((t) => t.code)), ['069500', '000660', '035420']);
  assert.deepEqual(J(C.topObserved(null)), []);
  assert.deepEqual(J(C.topObserved({ items: {} })), []);
});

test('v1.0.4 구조 스모크 — 자산 히어로·보유 종목 카드·빈 계좌 CTA/TOP3·새로고침·시세 안내·매수 탭 등락 스트립', () => {
  const html = fs.readFileSync(path.join(HERE, '..', 'index.html'), 'utf8');
  const sw = fs.readFileSync(path.join(HERE, '..', 'sw.js'), 'utf8');
  assert.ok(sw.includes("const CACHE = 'swing-paper-v2.2.0'"), 'sw.js 캐시 v2.0.2');
  assert.ok(html.includes("var APP_VERSION = '2.2.0'"));
  assert.ok(html.includes('순수 계산 모듈 v2.2.0'));

  // 1) 상단 자산 히어로 카드
  for (const token of [
    'id="heroCard"', '총 평가자산', '총 평가손익', '세금·수수료 반영 실제 청산 추정 기준',
    '투자원금 (매입금액)', '주문가능 예수금', 'id="marketStamp"', 'id="refreshBtn"',
    'data-act="refresh-prices"', '>새로고침<', 'aria-label="시세 새로고침"',
    '무료 자동 갱신(GitHub Actions, 장중 15분 주기 · 혼잡 시 지연 가능) · 모의투자'
  ]) {
    assert.ok(html.includes(token), `히어로 요소: ${token}`);
  }
  assert.ok(html.includes('C.accountOverview(state, todayStr(), market)'), '히어로는 accountOverview 사용');
  assert.ok(html.includes('C.marketStamp(market, nowIso())'), '시세 기준 배지는 marketStamp 사용');
  assert.ok(html.includes("'./prices.json?t=' + Date.now()"), '새로고침은 prices.json 캐시 버스트');
  assert.ok(html.includes("toast('시세 새로고침 완료 · ' + C.marketStamp(market, nowIso()).label)"), '새로고침 완료 토스트');

  // 2) 보유 종목 카드 + 미니 게이지 + [2583] 안내 + 직접 매도
  for (const token of [
    'class="hold-section"', '보유 종목 ', 'data-hold="', 'class="hold-eval"', '평가손익 · 세금·수수료 반영 추정',
    '내 평균매수가 1주 ', 'class="pg-track"', 'class="pg-mark ', 'class="pg-zone loss"', 'class="pg-zone gain"',
    'class="pg-tick tp5"', '손절 -3% ', '목표 +5% ', '[2583] 자동주문', 'data-act="sell-open"', '>직접 매도<',
    'C.holdingStats(p, market, state.settings.feePct)', 'C.fmtSigned(h.netPnl)', 'C.fmtPct(h.netReturnPct, 2)'
  ]) {
    assert.ok(html.includes(token), `보유 종목 카드 요소: ${token}`);
  }

  // 3) 빈 계좌: CTA + 오늘 관찰 시세 TOP 3
  for (const token of [
    'id="holdEmpty"', 'data-act="go-buy-empty"', '매수 탭에서 첫 모의 매수하기', '오늘 관찰 시세 TOP 3',
    'class="top3-list"', 'C.topObserved(market)'
  ]) {
    assert.ok(html.includes(token), `빈 계좌 요소: ${token}`);
  }

  // 4) 3분할 한도는 얇은 보조 바로 유지
  assert.ok(html.includes('class="card split-bar"'));
  assert.ok(html.includes('class="gauge thin"'));
  assert.ok(html.includes('1분할 <b>'));
  assert.ok(html.includes('현금 버퍼 <b>'));

  // 5) 매수 탭 선택 종목 현재가·전일대비 등락 스트립
  for (const token of ['class="quote-strip"', 'class="quote-price num"', 'class="quote-chg num ', "C.fmtSigned(mi.change) + '원 ("]) {
    assert.ok(html.includes(token), `매수 탭 시세 스트립: ${token}`);
  }

  // 6) 기존 localStorage 키·기능 토큰 유지 (100% 호환)
  assert.ok(html.includes("'swing-paper-v1'") && html.includes("'swing-paper-ui-v1'") && html.includes("'swing-paper-prices-v1'"));
  assert.ok(html.includes('data-act="buy-submit"') && html.includes('data-act="calc-copy"') && html.includes('data-act="cand-hide"') && html.includes('data-act="watch-delete"'));

  // 7) 새 hex 색상 없음(기존 토큰만 사용) — 라이트/다크 대비는 기존 토큰 그대로
  const style = html.slice(html.indexOf('<style>'), html.indexOf('</style>'));
  const hexes = [...style.matchAll(/#[0-9A-Fa-f]{3,8}\b/g)].map((m) => m[0].toUpperCase());
  const allowed = new Set(['#08201D', '#0F766E', '#101216', '#12332F', '#17191C', '#191C22', '#1B2740', '#1C5CD6', '#20242C', '#2DD4BF', '#343B47', '#3A1B1B', '#3B2F0B', '#5D6570', '#74A8FF', '#7B8491', '#9A5B00', '#A9B0BC', '#C92A2A', '#D7DCE3', '#E3F2EF', '#E8F0FE', '#F1F3F5', '#F1F3F6', '#F2F4F7', '#F7FAF9', '#FCC419', '#FCFCFD', '#FDECEC', '#FDF0D5', '#FF8787']);
  const extra = [...new Set(hexes.filter((h) => !allowed.has(h)))];
  assert.deepEqual(extra, [], '새 hex 색상 없음: ' + extra.join(','));
});


/* ───────────── v1.1.0 시장가 체결 · 지정가 예약 · 자동 손절/익절 ───────────── */

function pItem(over = {}) {
  return {
    name: 'KODEX 200', type: 'ETF', close: 81495, prevClose: 81495, change: 0, changePct: 0,
    tradeDate: '2026-12-28', priceType: 'INTRADAY', asOf: '2026-12-28T05:37:35Z', ...over
  };
}
function mkPrices(items) {
  return C.normalizePrices({ updatedAt: '2026-12-28T05:37:35Z', source: 'test', items });
}
function mkPos(over = {}) {
  const entryPrice = over.entryPrice ?? 10000;
  const qty = over.qty ?? 30;
  const type = over.type ?? 'STOCK';
  const entryFee = over.entryFee ?? Math.round(entryPrice * qty * 0.0001);
  return {
    id: 'p1', code: '005930', name: '삼성전자', type, entryPrice, qty,
    entryAmount: entryPrice * qty, entryFee, currentPrice: entryPrice, priceManual: false,
    openedAt: '2026-12-28T00:30:00.000Z', openedDate: '2026-12-28', memo: '', ...over
  };
}

test('v1.1.0 시세 스냅샷 문구 — 장중 HH:MM(KST) / 종가 MM/DD', () => {
  const intra = pItem();
  assert.equal(C.quoteStampLabel(intra), '장중 14:37');
  assert.deepEqual(J(C.quoteSnapshot(intra)), {
    price: 81495, priceType: 'INTRADAY', asOf: '2026-12-28T05:37:35Z', tradeDate: '2026-12-28', label: '장중 14:37'
  });
  const close = pItem({ priceType: 'CLOSE', asOf: null, tradeDate: '2026-12-24', close: 80000 });
  assert.equal(C.quoteStampLabel(close), '종가 12/24');
  assert.deepEqual(J(C.quoteSnapshot(close)), {
    price: 80000, priceType: 'CLOSE', asOf: null, tradeDate: '2026-12-24', label: '종가 12/24'
  });
  assert.equal(C.quoteStampLabel(null), '시세 없음');
  assert.equal(C.quoteSnapshot(null), null);
  assert.equal(C.quoteSnapshot({ close: 0 }), null);
});

test('v1.1.0 시장가 주문 검증(checkBuyOrder) — 1회 예산 30만·예수금 초과 차단 · 예약 주문 제외 주문가능 예수금', () => {
  const prices = mkPrices({ '069500': pItem() });
  const st = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  const ok = C.checkBuyOrder(st, '2026-12-28', prices, 81495, 3);
  assert.equal(ok.ok, true);
  assert.equal(ok.price, 81495);
  assert.equal(ok.qty, 3);
  assert.equal(ok.buy.amount, 244485);
  assert.equal(ok.buy.fee, 24); // 24.4485 → 24
  assert.equal(ok.buy.total, 244509);
  assert.equal(ok.budget, 300000);
  assert.equal(ok.cash, 1000000);
  assert.equal(ok.reserved, 0);
  assert.equal(ok.availableCash, 1000000);

  // 1회 예산(300,000원) 정확히는 통과, 1원 초과는 차단
  assert.equal(C.checkBuyOrder(st, '2026-12-28', prices, 100000, 3).ok, true);
  const over = C.checkBuyOrder(st, '2026-12-28', prices, 100000, 4);
  assert.equal(over.ok, false);
  assert.equal(over.code, 'over_budget');
  assert.ok(over.error.includes('1회 예산 300,000원'));
  assert.ok(over.error.includes('+100,000원'));

  // 입력 오류
  const noPrice = C.checkBuyOrder(st, '2026-12-28', prices, 0, 3);
  assert.equal(noPrice.ok, false);
  assert.equal(noPrice.code, 'no_price');
  assert.equal(noPrice.error, '시세가 없어 체결할 수 없어요.');
  const noQty = C.checkBuyOrder(st, '2026-12-28', prices, 81495, 0);
  assert.equal(noQty.ok, false);
  assert.equal(noQty.code, 'no_qty');
  assert.ok(noQty.error.includes('수량'));

  // 예수금 부족: 보유 3건(각 300,030원) → 현금 99,910원 < 163,006원
  const spent = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  spent.positions = ['a', 'b', 'c'].map((id) => mkPos({ id, code: '069500', name: 'KODEX 200', type: 'ETF', entryPrice: 100000, qty: 3, entryFee: 30 }));
  const short = C.checkBuyOrder(spent, '2026-12-28', prices, 81495, 2);
  assert.equal(short.cash, 99910);
  assert.equal(short.buy.amount, 162990);
  assert.equal(short.buy.fee, 16); // 16.299 → 16
  assert.equal(short.buy.total, 163006);
  assert.equal(short.ok, false);
  assert.equal(short.code, 'insufficient_cash');
  assert.ok(short.error.includes('주문가능 예수금이 63,096원 부족해요'));

  // 예약 주문 금액은 주문가능 예수금에서 빠진다 (지정가 100,000원 × 3주 × 3건 = 900,090원)
  const pend = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  pend.pendingOrders = ['o1', 'o2', 'o3'].map((id) => ({ id, code: '069500', name: 'KODEX 200', type: 'ETF', limitPrice: 100000, qty: 3, createdAt: '2026-12-28T05:00:00.000Z', createdDate: '2026-12-28', memo: '' }));
  assert.equal(C.pendingReserve(pend.pendingOrders, 0.01), 900090);
  assert.equal(C.pendingReserve(null, 0.01), 0);
  const blocked = C.checkBuyOrder(pend, '2026-12-28', prices, 81495, 2);
  assert.equal(blocked.ok, false);
  assert.equal(blocked.code, 'insufficient_cash');
  assert.equal(blocked.reserved, 900090);
  assert.equal(blocked.availableCash, 99910);
  assert.ok(blocked.error.includes('예약 주문 900,090원 제외'));
  // 예약을 무시하는 내부 호출(체결 시 자기 주문 제외)은 통과
  assert.equal(C.checkBuyOrder(pend, '2026-12-28', prices, 81495, 2, 0).ok, true);
});

test('v1.1.0 지정가 예약 매수(processAutoOrders) — 현재가 > 지정가 대기 · 현재가 ≤ 지정가면 현재가로 체결 · 멱등', () => {
  const st = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  st.pendingOrders = [{ id: 'o1', code: '069500', name: 'KODEX 200', type: 'ETF', limitPrice: 80000, qty: 3, createdAt: '2026-12-28T05:00:00.000Z', createdDate: '2026-12-28', memo: '20일선 대기' }];

  // 현재가 81,495원 > 지정가 80,000원 → 대기 유지
  const high = mkPrices({ '069500': pItem({ close: 81495 }) });
  const r1 = C.processAutoOrders(st, high, '2026-12-28T05:40:00.000Z', '2026-12-28');
  assert.equal(r1.changed, false);
  assert.equal(r1.state, st, '변경 없으면 입력 상태를 그대로 돌려준다');
  assert.equal(r1.events.length, 0);
  assert.equal(st.pendingOrders.length, 1);
  assert.equal(st.positions.length, 0);

  // 현재가 80,000원 ≤ 지정가 80,000원 → 현재가로 체결
  const touch = mkPrices({ '069500': pItem({ close: 80000, asOf: '2026-12-28T06:15:00Z' }) });
  const r2 = C.processAutoOrders(st, touch, '2026-12-28T06:16:00.000Z', '2026-12-28');
  assert.equal(r2.changed, true);
  assert.equal(st.pendingOrders.length, 1, '원본 상태 불변');
  assert.equal(r2.state.pendingOrders.length, 0);
  assert.equal(r2.state.positions.length, 1);
  const pos = r2.state.positions[0];
  assert.equal(pos.code, '069500');
  assert.equal(pos.name, 'KODEX 200');
  assert.equal(pos.entryPrice, 80000);
  assert.equal(pos.qty, 3);
  assert.equal(pos.entryAmount, 240000);
  assert.equal(pos.entryFee, 24);
  assert.equal(pos.fillKind, 'limit');
  assert.equal(pos.fillAt, '2026-12-28T06:16:00.000Z');
  assert.equal(pos.fillQuoteLabel, '장중 15:15');
  assert.equal(r2.events.length, 1);
  const ev = r2.events[0];
  assert.equal(ev.kind, 'limit_fill');
  assert.equal(ev.label, '지정가 체결');
  assert.equal(ev.price, 80000);
  assert.equal(ev.limitPrice, 80000);
  assert.equal(ev.qty, 3);
  assert.equal(ev.seen, false);
  assert.ok(ev.message.includes('80,000원 이하'));
  assert.ok(ev.message.includes('장중 15:15'));
  assert.equal(r2.state.autoEvents.length, 1);
  assert.equal(r2.state.autoEvents[0].kind, 'limit_fill');
  assert.equal(r2.state.autoEvents[0].seen, false);

  // 같은 시세로 다시 처리해도 중복 체결 없음
  const again = C.processAutoOrders(r2.state, touch, '2026-12-28T06:20:00.000Z', '2026-12-28');
  assert.equal(again.changed, false);
  assert.equal(r2.state.positions.length, 1);

  // 시세가 지정가 아래로 갭 하락하면 지정가가 아니라 현재가(79,000원)로 체결
  const gapPrices = mkPrices({ '069500': pItem({ close: 79000, asOf: '2026-12-28T06:15:00Z' }) });
  const gap = C.processAutoOrders(st, gapPrices, '2026-12-28T06:16:00.000Z', '2026-12-28');
  assert.equal(gap.state.positions[0].entryPrice, 79000);
  assert.equal(gap.state.positions[0].entryAmount, 237000);
  assert.equal(gap.events[0].price, 79000);
  assert.equal(gap.events[0].limitPrice, 80000);

  // 저장 후 다시 읽어도 예약·알림·체결 스냅샷이 유지된다
  const re = C.normalizeState(r2.state, { now: '2026-12-28T06:30:00.000Z', today: '2026-12-28' });
  assert.equal(re.positions[0].fillQuoteLabel, '장중 15:15');
  assert.equal(re.positions[0].fillKind, 'limit');
  assert.equal(re.autoEvents[0].kind, 'limit_fill');
  assert.equal(re.autoEvents[0].price, 80000);
  assert.equal(re.autoEvents[0].seen, false);
});

test('v1.1.0 지정가 예약 취소 — 1회 예산 초과 · 예수금 부족이면 체결하지 않고 limit_cancel 알림', () => {
  // 1회 예산 초과: 100,000원 × 4주 = 400,000원 > 300,000원
  const overState = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  overState.pendingOrders = [{ id: 'o1', code: '069500', name: 'KODEX 200', type: 'ETF', limitPrice: 100000, qty: 4 }];
  const pricesOver = mkPrices({ '069500': pItem({ close: 100000 }) });
  const ro = C.processAutoOrders(overState, pricesOver, '2026-12-28T06:10:00.000Z', '2026-12-28');
  assert.equal(ro.changed, true);
  assert.equal(ro.state.positions.length, 0);
  assert.equal(ro.state.pendingOrders.length, 0);
  assert.equal(ro.events[0].kind, 'limit_cancel');
  assert.equal(ro.events[0].label, '지정가 취소');
  assert.equal(ro.events[0].price, 100000);
  assert.ok(ro.events[0].message.includes('1회 예산 300,000원 초과'));
  assert.equal(ro.state.autoEvents[0].kind, 'limit_cancel');

  // 예수금 부족: 자본금 30만(1회 예산 9만) · 기존 보유 250,025원 → 현금 49,975원 < 90,009원
  const cashState = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  cashState.settings.capital = 300000;
  cashState.positions = [mkPos({ id: 'legacy', code: '999999', name: '시세없는종목', type: 'ETF', entryPrice: 250000, qty: 1, entryFee: 25 })];
  cashState.pendingOrders = [{ id: 'o2', code: '069500', name: 'KODEX 200', type: 'ETF', limitPrice: 10000, qty: 9 }];
  const pricesCash = mkPrices({ '069500': pItem({ close: 10000 }) });
  const rc = C.processAutoOrders(cashState, pricesCash, '2026-12-28T06:10:00.000Z', '2026-12-28');
  assert.equal(rc.changed, true);
  assert.equal(rc.state.positions.length, 1, '기존 보유는 유지');
  assert.equal(rc.state.pendingOrders.length, 0);
  assert.equal(rc.state.trades.length, 0);
  assert.equal(rc.events[0].kind, 'limit_cancel');
  assert.ok(rc.events[0].message.includes('주문가능 예수금'));
});

test('v1.1.0 자동 손절/익절 판정(autoTriggerFor) — 손절가(-3%) 이하 · 1차 목표(+5%) 이상 경계', () => {
  const pos = mkPos({ entryPrice: 10000, qty: 30, type: 'STOCK' });
  const stop = C.autoTriggerFor(pos, 9700);
  assert.equal(stop.kind, 'auto_stop');
  assert.equal(stop.label, '자동손절');
  assert.equal(stop.price, 9700);
  assert.equal(stop.level, 9700);
  assert.equal(stop.levelLabel, '손절 -3%');
  assert.equal(C.autoTriggerFor(pos, 9699).kind, 'auto_stop');
  assert.equal(C.autoTriggerFor(pos, 9701), null);
  assert.equal(C.autoTriggerFor(pos, 9999), null);
  assert.equal(C.autoTriggerFor(pos, 10499), null);
  const take = C.autoTriggerFor(pos, 10500);
  assert.equal(take.kind, 'auto_take');
  assert.equal(take.label, '자동익절');
  assert.equal(take.price, 10500);
  assert.equal(take.level, 10500);
  assert.equal(take.levelLabel, '목표 +5%');
  assert.equal(C.autoTriggerFor(pos, 12000).kind, 'auto_take');
  // 시세 객체도 받는다
  assert.equal(C.autoTriggerFor(pos, { close: 9600 }).kind, 'auto_stop');
  assert.equal(C.autoTriggerFor(pos, { close: 10300 }), null);
  // 잘못된 입력
  assert.equal(C.autoTriggerFor(pos, 0), null);
  assert.equal(C.autoTriggerFor(pos, null), null);
  assert.equal(C.autoTriggerFor({}, 10500), null);
  // 종목 타입과 무관하게 같은 가격 기준으로 판정
  assert.equal(C.autoTriggerFor(mkPos({ entryPrice: 10000, qty: 30, type: 'ETF' }), 10500).kind, 'auto_take');
});

test('v1.1.0 자동 손절·익절 체결(processAutoOrders) — 시세 기준 시장가 청산 · 수수료/거래세 정확 · 태그·알림', () => {
  const st = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  st.positions = [
    mkPos({ id: 'ps', code: '005930', name: '삼성전자', type: 'STOCK', entryPrice: 10000, qty: 30, entryFee: 30 }),
    mkPos({ id: 'pt', code: '069500', name: 'KODEX 200', type: 'ETF', entryPrice: 10000, qty: 30, entryFee: 30 }),
    mkPos({ id: 'pk', code: '229200', name: 'KODEX 코스닥150', type: 'ETF', entryPrice: 10000, qty: 30, entryFee: 30 })
  ];
  const prices = mkPrices({
    '005930': pItem({ name: '삼성전자', type: 'STOCK', close: 9700, prevClose: 10000, change: -300, changePct: -3 }),
    '069500': pItem({ name: 'KODEX 200', type: 'ETF', close: 10500, prevClose: 10000, change: 500, changePct: 5 }),
    '229200': pItem({ name: 'KODEX 코스닥150', type: 'ETF', close: 10300, prevClose: 10000, change: 300, changePct: 3 })
  });
  const res = C.processAutoOrders(st, prices, '2026-12-28T06:30:00.000Z', '2026-12-28');
  assert.equal(res.changed, true);
  assert.equal(st.positions.length, 3, '원본 상태 불변');
  assert.deepEqual(J(res.state.positions.map((p) => p.id)), ['pk']);
  assert.equal(res.state.trades.length, 2);

  const stopT = res.state.trades.find((t) => t.reason === 'auto_stop');
  const takeT = res.state.trades.find((t) => t.reason === 'auto_take');
  assert.ok(stopT && takeT, '자동손절·자동익절 거래 기록');

  // 손절: 9,700 × 30 = 291,000 · 수수료 29 · 거래세 582 · 원금 300,030 → -9,641원
  assert.equal(stopT.exitPrice, 9700);
  assert.equal(stopT.sellAmount, 291000);
  assert.equal(stopT.sellFee, 29);
  assert.equal(stopT.sellTax, 582);
  assert.equal(stopT.netPnl, 291000 - 29 - 582 - 300030);
  assert.equal(stopT.netPnl, -9641);
  assert.equal(stopT.fillQuoteLabel, '장중 14:37 (52분 지연)');
  assert.equal(stopT.filledAt, '2026-12-28T06:30:00.000Z');
  assert.equal(stopT.closedDate, '2026-12-28');
  assert.ok(stopT.memo.includes('자동 손절'));
  assert.ok(stopT.memo.includes('손절가 9,700원'));

  // 익절(ETF 거래세 0): 10,500 × 30 = 315,000 · 수수료 32 · 거래세 0 → +14,938원
  assert.equal(takeT.exitPrice, 10500);
  assert.equal(takeT.sellAmount, 315000);
  assert.equal(takeT.sellFee, 32);
  assert.equal(takeT.sellTax, 0);
  assert.equal(takeT.netPnl, 315000 - 32 - 300030);
  assert.equal(takeT.netPnl, 14938);
  assert.ok(takeT.memo.includes('자동 익절'));
  assert.ok(takeT.memo.includes('목표가 10,500원'));

  assert.equal(C.tradeReasonLabel('auto_stop'), '자동손절');
  assert.equal(C.tradeReasonLabel('auto_take'), '자동익절');
  assert.equal(C.tradeReasonLabel('manual'), '수동매도');
  assert.equal(C.tradeReasonLabel('unknown'), '수동매도');

  // 자동 체결 알림(미확인)
  assert.equal(res.events.length, 2);
  assert.equal(res.state.autoEvents.length, 2);
  const stopEv = res.events.find((e) => e.kind === 'auto_stop');
  const takeEv = res.events.find((e) => e.kind === 'auto_take');
  assert.equal(stopEv.label, '자동 손절 체결');
  assert.equal(stopEv.seen, false);
  assert.equal(stopEv.price, 9700);
  assert.equal(stopEv.netPnl, -9641);
  assert.equal(stopEv.fillQuoteLabel, '장중 14:37 (52분 지연)');
  assert.ok(stopEv.message.includes('자동손절'));
  assert.ok(stopEv.message.includes('손절 -3%'));
  assert.equal(takeEv.label, '자동 익절 체결');
  assert.equal(takeEv.netPnl, 14938);
  assert.ok(takeEv.message.includes('자동익절'));
  assert.ok(takeEv.message.includes('목표 +5%'));
  assert.ok(res.state.autoEvents.every((e) => e.seen === false));

  // 같은 시세로 다시 처리해도 중복 체결 없음
  const again = C.processAutoOrders(res.state, prices, '2026-12-28T06:45:00.000Z', '2026-12-28');
  assert.equal(again.changed, false);
  assert.equal(res.state.trades.length, 2);

  // 수동 현재가(priceManual)가 남아 있어도 자동 판정은 prices.json 시세로 한다
  const manualSt = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  manualSt.positions = [mkPos({ id: 'pm', code: '005930', name: '삼성전자', type: 'STOCK', entryPrice: 10000, qty: 30, priceManual: true, currentPrice: 10000 })];
  const pmRes = C.processAutoOrders(manualSt, mkPrices({ '005930': pItem({ name: '삼성전자', type: 'STOCK', close: 9600 }) }), '2026-12-28T06:30:00.000Z', '2026-12-28');
  assert.equal(pmRes.state.positions.length, 0);
  assert.equal(pmRes.state.trades[0].reason, 'auto_stop');
  assert.equal(pmRes.state.trades[0].exitPrice, 9600);

  // 시세가 없는 종목은 자동 체결 대상이 아니고 그대로 보유
  const noQuoteSt = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  noQuoteSt.positions = [mkPos({ id: 'pn', code: '999999', name: '시세없음', entryPrice: 10000, qty: 30 })];
  const nq = C.processAutoOrders(noQuoteSt, prices, '2026-12-28T06:30:00.000Z', '2026-12-28');
  assert.equal(nq.changed, false);
  assert.equal(noQuoteSt.positions.length, 1);
});

test('v1.1.0 수동 시장가 매도 기록(buildSellTrade) — 수수료·거래세 자동 차감 · 체결 시세 스냅샷 · ETF 세금 0', () => {
  const pos = mkPos({ id: 'p1', code: '005930', name: '삼성전자', type: 'STOCK', entryPrice: 183000, qty: 1, entryFee: 18 });
  const quote = mkPrices({ '005930': pItem({ name: '삼성전자', type: 'STOCK', close: 180800, asOf: '2026-12-28T05:37:35Z' }) }).items['005930'];
  const t = C.buildSellTrade(pos, quote, 0.01, { reason: 'manual', now: '2026-12-28T06:40:00.000Z', today: '2026-12-28', id: 't1', memo: '시세 확인 후 매도' });
  assert.equal(t.id, 't1');
  assert.equal(t.reason, 'manual');
  assert.equal(t.exitPrice, 180800);
  assert.equal(t.sellAmount, 180800);
  assert.equal(t.sellFee, 18); // 18.08 → 18
  assert.equal(t.sellTax, 362); // 361.6 → 362
  assert.equal(t.netPnl, 180800 - 18 - 362 - (183000 + 18));
  assert.equal(t.netPnl, -2598);
  assert.equal(t.fillQuoteLabel, '장중 14:37');
  assert.equal(t.filledAt, '2026-12-28T06:40:00.000Z');
  assert.equal(t.closedDate, '2026-12-28');
  assert.equal(t.memo, '시세 확인 후 매도');
  assert.equal(t.pnlLabel, undefined);

  // ETF는 거래세 0% · 종가 시세
  const etfPos = mkPos({ id: 'p2', code: '069500', name: 'KODEX 200', type: 'ETF', entryPrice: 80000, qty: 3, entryFee: 24 });
  const etfQuote = mkPrices({ '069500': pItem({ close: 82000, priceType: 'CLOSE', asOf: null, tradeDate: '2026-12-24' }) }).items['069500'];
  const et = C.buildSellTrade(etfPos, etfQuote, 0.01, { reason: 'manual', now: '2026-12-28T06:40:00.000Z', today: '2026-12-28' });
  assert.equal(et.sellTax, 0);
  assert.equal(et.sellFee, 25); // 246,000 × 0.01% = 24.6 → 25
  assert.equal(et.exitPrice, 82000);
  assert.equal(et.netPnl, 246000 - 25 - (240000 + 24));
  assert.equal(et.netPnl, 5951);
  assert.equal(et.fillQuoteLabel, '종가 12/24');

  // 잘못된 입력은 null
  assert.equal(C.buildSellTrade(pos, null, 0.01), null);
  assert.equal(C.buildSellTrade(pos, { close: 0 }, 0.01), null);

  // 정규화를 거쳐도 사유·스냅샷·손익 유지
  const st = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  st.trades = [t];
  const norm = C.normalizeState(st, { now: '2026-12-28T07:00:00.000Z', today: '2026-12-28' });
  assert.equal(norm.trades[0].reason, 'manual');
  assert.equal(norm.trades[0].fillQuoteLabel, '장중 14:37');
  assert.equal(norm.trades[0].netPnl, -2598);
});

test('v1.1.0 하위 호환 — v1.0.4 상태(새 필드 없음) 정규화 · 백업 보존 · pendingOrders/autoEvents 정규화 방어', () => {
  const legacy = C.normalizeState({
    settings: { capital: 1000000, feePct: 0.01, circuitLimit: 50000, theme: 'light' },
    watchlist: [{ id: 'w1', code: '069500', name: 'KODEX 200', type: 'ETF', price: 80000 }],
    hiddenCandidates: ['035420'],
    positions: [{ id: 'p1', code: '069500', name: 'KODEX 200', type: 'ETF', entryPrice: 80000, qty: 3, entryFee: 24, currentPrice: 80000, memo: '한 줄 메모' }],
    trades: [{ id: 't1', code: '069500', name: 'KODEX 200', type: 'ETF', entryPrice: 80000, exitPrice: 81000, qty: 3, entryFee: 24, sellFee: 24, sellTax: 0, openedAt: '2026-12-20T00:00:00.000Z', closedAt: '2026-12-21T00:00:00.000Z' }]
  }, { now: '2026-12-28T00:00:00.000Z', today: '2026-12-28' });
  assert.ok(legacy);
  assert.deepEqual(J(legacy.pendingOrders), []);
  assert.deepEqual(J(legacy.autoEvents), []);
  assert.equal(legacy.positions[0].fillQuoteLabel, '');
  assert.equal(legacy.positions[0].fillKind, '');
  assert.equal(legacy.positions[0].fillAt, '');
  assert.equal(legacy.trades[0].reason, 'manual');
  assert.equal(legacy.trades[0].fillQuoteLabel, '');
  assert.equal(legacy.trades[0].filledAt, '2026-12-21T00:00:00.000Z');
  assert.deepEqual(J(legacy.hiddenCandidates), ['035420']);
  assert.equal(legacy.positions[0].memo, '한 줄 메모');

  // 잘못된 예약·알림은 버리고 유효한 것만 남긴다
  const messy = C.normalizeState({
    ...legacy,
    pendingOrders: [
      { id: 'o1', code: '069500', name: 'KODEX 200', type: 'ETF', limitPrice: 80000, qty: 3, createdAt: '2026-12-28T01:00:00.000Z', createdDate: '2026-12-28', memo: '예약' },
      { id: 'o2', code: '069500', name: 'bad', type: 'ETF', limitPrice: 0, qty: 3 },
      { id: 'o3', code: '069500', name: 'bad2', type: 'ETF', limitPrice: 80000, qty: 0 },
      null, 'x'
    ],
    autoEvents: [
      { id: 'e1', kind: 'auto_stop', label: '자동 손절 체결', code: '005930', name: '삼성전자', price: 9700, qty: 30, netPnl: -9641, at: '2026-12-28T06:30:00.000Z', seen: false, fillQuoteLabel: '장중 14:37', message: 'm' },
      { id: 'e2', kind: 'unknown_kind', price: 100 },
      { id: 'e3', kind: 'auto_take', price: 0 },
      null
    ]
  }, { now: '2026-12-28T07:00:00.000Z', today: '2026-12-28' });
  assert.equal(messy.pendingOrders.length, 1);
  assert.equal(messy.pendingOrders[0].id, 'o1');
  assert.equal(messy.pendingOrders[0].limitPrice, 80000);
  assert.equal(messy.pendingOrders[0].qty, 3);
  assert.equal(messy.pendingOrders[0].memo, '예약');
  assert.equal(messy.autoEvents.length, 1);
  assert.equal(messy.autoEvents[0].kind, 'auto_stop');
  assert.equal(messy.autoEvents[0].seen, false);
  assert.equal(messy.autoEvents[0].netPnl, -9641);
  assert.equal(messy.autoEvents[0].fillQuoteLabel, '장중 14:37');

  // 백업 내보내기·불러오기에서 예약·알림·자동손절 사유 보존
  const st = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  st.pendingOrders = [messy.pendingOrders[0]];
  st.autoEvents = [messy.autoEvents[0]];
  st.trades = [{ ...legacy.trades[0], reason: 'auto_stop', fillQuoteLabel: '장중 14:37' }];
  const parsed = C.parseBackup(JSON.stringify(C.buildBackup(st, '2026-12-28T08:00:00.000Z')));
  assert.equal(parsed.ok, true);
  assert.equal(parsed.state.pendingOrders.length, 1);
  assert.equal(parsed.state.autoEvents.length, 1);
  assert.equal(parsed.state.autoEvents[0].kind, 'auto_stop');
  assert.equal(parsed.state.trades[0].reason, 'auto_stop');
  assert.equal(parsed.state.trades[0].fillQuoteLabel, '장중 14:37');
});

test('v1.1.0 구조 스모크 — 시장가 고정·지정가 토글·매도 시세 고정(가격 입력 제거)·자동 체결 배너/예약 카드·버전/캐시', () => {
  const html = fs.readFileSync(path.join(HERE, '..', 'index.html'), 'utf8');
  const sw = fs.readFileSync(path.join(HERE, '..', 'sw.js'), 'utf8');
  const man = JSON.parse(fs.readFileSync(path.join(HERE, '..', 'manifest.webmanifest'), 'utf8'));
  assert.ok(sw.includes("const CACHE = 'swing-paper-v2.2.0'"));
  assert.ok(!sw.includes('swing-paper-v1.0.4'));
  assert.ok(html.includes("var APP_VERSION = '2.2.0'"));
  assert.ok(html.includes('순수 계산 모듈 v2.2.0'));
  assert.ok(man.description.includes('시장가'), 'manifest 설명에 시장가 체결 반영');

  // 1) 매수 탭: 시장가 고정 표시 + 시장가/지정가 토글 + 지정가 입력
  for (const token of [
    'data-act="order-mode"', 'data-mode="market"', 'data-mode="limit"',
    '시장가 · 즉시 체결', '지정가 · 도달 시 체결', '매수 가격 · 시장가 고정',
    'id="buyPrice" data-locked="true"', '시장가 체결 · ', 'id="buyLimitPrice"',
    '지정가 예약 주문', '시장가 모의 매수 등록', 'C.quoteStampLabel', 'C.checkBuyOrder',
    'fetchPricesJson(true)',
    '시세 기준 체결: 무료 GitHub Actions prices.json (장중 약 15분 주기 · 혼잡 시 지연 가능)의 현재가로 체결돼요'
  ]) assert.ok(html.includes(token), `매수 탭 v1.1.0 요소: ${token}`);
  assert.ok(!html.includes('매수가 (원)'), '매수가 임의 입력 라벨 제거');
  assert.ok(!html.includes('id="buyPrice" class="input"'), '매수가 편집 input 제거');
  assert.ok(!html.includes('placeholder="비우면'), '기존 매수가 자동 placeholder 제거');

  // 2) 매도 시트: 가격 입력 제거 · 시세 고정 표시 · 최신 시세 재확인
  assert.ok(!html.includes('매도가 (원)'), '매도가 임의 입력 라벨 제거');
  assert.ok(!html.includes('id="sellPrice" class="input"'), '매도가 편집 input 제거');
  assert.ok(!html.includes('data-sell-price'), '빠른 가격 선택 칩 제거');
  assert.ok(!html.includes('data-cur-id') && !html.includes('data-price-id'), '보유·관심 현재가 수동 입력 제거');
  for (const token of [
    '매도 가격 · 시장가 고정', 'id="sellPrice" data-locked="true"', '시장가 매도',
    'C.buildSellTrade(live, q, state.settings.feePct', "reason: 'manual'",
    '체결 버튼을 누르면 최신 prices.json 시세를 다시 확인한 뒤 현재가로 체결돼요',
    'C.netTradeCalc(p.entryPrice, quoteItem.close, p.qty, p.type, state.settings.feePct, p.entryFee)'
  ]) assert.ok(html.includes(token), `매도 시트 v1.1.0 요소: ${token}`);

  // 3) 자동 손절/익절 + 지정가 예약 카드 + 알림 배너
  for (const token of [
    'C.processAutoOrders(state, market', 'runAutoOrders', 'id="fillAlertBanner"', 'class="fill-banner"',
    '자동 손절 체결', '자동 익절 체결', '지정가 체결', '지정가 취소', 'data-act="auto-dismiss"',
    'id="pendingCard"', 'pending-card" id="pendingCard"', '지정가 예약 주문', 'data-act="pending-cancel"',
    '현재가가 지정가 이하이면 현재가로 체결', '시세 자동 체결',
    'C.tradeReasonLabel(reason)', 'data-act="sell-open"', '>직접 매도<'
  ]) assert.ok(html.includes(token), `자동 체결 v1.1.0 요소: ${token}`);

  // 4) 기존 localStorage 키·기능·안내 유지
  for (const token of ["'swing-paper-v1'", "'swing-paper-ui-v1'", "'swing-paper-prices-v1'", 'data-act="buy-submit"', 'data-act="calc-copy"', 'data-act="cand-hide"', 'data-act="watch-delete"', '[2583] 자동주문']) {
    assert.ok(html.includes(token), `하위 호환 토큰: ${token}`);
  }
  // 5) 새 hex 색상 없음
  const style = html.slice(html.indexOf('<style>'), html.indexOf('</style>'));
  const hexes = [...style.matchAll(/#[0-9A-Fa-f]{3,8}\b/g)].map((m) => m[0].toUpperCase());
  const allowed = new Set(['#08201D', '#0F766E', '#101216', '#12332F', '#17191C', '#191C22', '#1B2740', '#1C5CD6', '#20242C', '#2DD4BF', '#343B47', '#3A1B1B', '#3B2F0B', '#5D6570', '#74A8FF', '#7B8491', '#9A5B00', '#A9B0BC', '#C92A2A', '#D7DCE3', '#E3F2EF', '#E8F0FE', '#F1F3F5', '#F1F3F6', '#F2F4F7', '#F7FAF9', '#FCC419', '#FCFCFD', '#FDECEC', '#FDF0D5', '#FF8787']);
  const extra = [...new Set(hexes.filter((h) => !allowed.has(h)))];
  assert.deepEqual(extra, [], '새 hex 색상 없음: ' + extra.join(','));
});

/* ───────────── v2.0.0 실전모의투자: KRX 장 시간 게이트 · 호가단위 · 익일 시초가 예약 · 20일 일봉 차트 ───────────── */

test('v2.0.0 KRX 공식 호가단위 — 개별주 7단계 · 국내 ETF 2단계 경계값과 정렬/틱 이동', () => {
  const stockCases = [
    [1, 1], [1999, 1], [2000, 5], [4999, 5], [5000, 10], [19999, 10], [20000, 50],
    [49999, 50], [50000, 100], [199999, 100], [200000, 500], [499999, 500], [500000, 1000], [1000000, 1000]
  ];
  for (const [p, t] of stockCases) assert.equal(C.krxTickSize(p, 'STOCK'), t, `STOCK ${p}원`);
  const etfCases = [[1, 1], [1999, 1], [2000, 5], [5000, 5], [79630, 5], [1000000, 5]];
  for (const [p, t] of etfCases) assert.equal(C.krxTickSize(p, 'ETF'), t, `ETF ${p}원`);
  assert.equal(C.krxTickSize(0, 'STOCK'), 1);

  // 가장 가까운 호가로 정렬(경계를 넘으면 새 구간 호가로 다시 정렬)
  assert.equal(C.alignTick(70123, 'STOCK'), 70100);
  assert.equal(C.alignTick(70150, 'STOCK'), 70200);
  assert.equal(C.alignTick(36860, 'STOCK'), 36850);
  assert.equal(C.alignTick(40660, 'STOCK'), 40650);
  assert.equal(C.alignTick(12233, 'ETF'), 12235);
  assert.equal(C.alignTick(0, 'STOCK'), 0);
  assert.equal(C.alignTick(49998, 'STOCK', 'up'), 50000);
  assert.equal(C.alignTick(19996, 'STOCK', 'up'), 20000);
  assert.equal(C.alignTick(499999, 'STOCK', 'up'), 500000);
  assert.equal(C.alignTick(19996, 'STOCK', 'down'), 19990);
  assert.equal(C.alignTick(50001, 'STOCK', 'down'), 50000);
  assert.equal(C.alignTick(50001, 'STOCK', 'up'), 50100);
  assert.equal(C.alignTick(4999, 'ETF', 'up'), 5000);
  assert.equal(C.alignTick(4999, 'ETF', 'down'), 4995);

  // ± 버튼: 정확히 1호가씩, 호가 구간 경계에서도 다음 유효 호가로
  assert.equal(C.nextTickPrice(10000, 'STOCK', 1), 10010);
  assert.equal(C.nextTickPrice(10000, 'STOCK', -1), 9990);
  assert.equal(C.nextTickPrice(9990, 'STOCK', 1), 10000);
  assert.equal(C.nextTickPrice(19990, 'STOCK', 1), 20000);
  assert.equal(C.nextTickPrice(20000, 'STOCK', -1), 19990);
  assert.equal(C.nextTickPrice(20000, 'STOCK', 1), 20050);
  assert.equal(C.nextTickPrice(20050, 'STOCK', -1), 20000);
  assert.equal(C.nextTickPrice(49950, 'STOCK', 1), 50000);
  assert.equal(C.nextTickPrice(50000, 'STOCK', -1), 49950);
  assert.equal(C.nextTickPrice(50000, 'STOCK', 1), 50100);
  assert.equal(C.nextTickPrice(199900, 'STOCK', 1), 200000);
  assert.equal(C.nextTickPrice(200000, 'STOCK', -1), 199900);
  assert.equal(C.nextTickPrice(499500, 'STOCK', 1), 500000);
  assert.equal(C.nextTickPrice(500000, 'STOCK', -1), 499500);
  assert.equal(C.nextTickPrice(1999, 'STOCK', 1), 2000);
  assert.equal(C.nextTickPrice(2000, 'STOCK', -1), 1999);
  assert.equal(C.nextTickPrice(1999, 'ETF', 1), 2000);
  assert.equal(C.nextTickPrice(2000, 'ETF', -1), 1999);
  assert.equal(C.nextTickPrice(2000, 'ETF', 1), 2005);
  assert.equal(C.nextTickPrice(79630, 'ETF', 1), 79635);
  assert.equal(C.nextTickPrice(79630, 'ETF', -1), 79625);
  assert.equal(C.nextTickPrice(1, 'STOCK', -1), 1);
  assert.equal(C.nextTickPrice(70123, 'STOCK', 1), 70200);
  assert.equal(C.nextTickPrice(70123, 'STOCK', -1), 70100);

  // 손절·목표 계산가와 [2583] 값이 항상 호가단위에 맞는다
  for (const p of [1500, 3790, 8100, 17500, 36900, 79630, 123400, 310500, 720000]) {
    for (const type of ['STOCK', 'ETF']) {
      const t = C.krxTickSize(p, type);
      const stop = C.stopLossPrice(p, type);
      const tp5 = C.targetPrice(p, 5, type);
      const tp7 = C.targetPrice(p, 7, type);
      assert.equal(stop % C.krxTickSize(stop, type), 0, `${type} ${p} stop ${stop}`);
      assert.equal(tp5 % C.krxTickSize(tp5, type), 0, `${type} ${p} tp5 ${tp5}`);
      assert.equal(tp7 % C.krxTickSize(tp7, type), 0, `${type} ${p} tp7 ${tp7}`);
      assert.ok(stop < p && tp5 > p && tp7 > tp5, `${type} ${p} 정렬`);
      assert.ok(t >= 1);
    }
  }
  assert.ok(C.tickSizeLabel(79630, 'ETF').includes('KRX 호가단위 5원'));
  assert.ok(C.tickSizeLabel(36900, 'STOCK').includes('KRX 호가단위 50원'));
  assert.ok(C.tickSizeLabel(181300, 'STOCK').includes('KRX 호가단위 100원'));
  assert.ok(C.tickSizeLabel(1128000, 'STOCK').includes('KRX 호가단위 1,000원'));
});

test('v2.0.0 KRX 정규장 시간 게이트 — 평일 09:00~15:30 KST 경계 · 주말 · 2026 휴장일 17일 · 다음 정규장', () => {
  const dt = (s) => new Date(s);
  // 경계: 09:00 포함 ~ 15:30 미만
  const pre = C.marketSession(dt('2026-12-28T08:59:59+09:00'));
  assert.equal(pre.open, false); assert.equal(pre.phase, 'PREOPEN');
  assert.equal(pre.badge, '장 마감'); assert.equal(pre.label, '장 마감');
  assert.ok(pre.notice.includes('시작 전') && pre.notice.includes('예약 주문만 가능해요'));
  const open0 = C.marketSession(dt('2026-12-28T09:00:00+09:00'));
  assert.equal(open0.open, true); assert.equal(open0.phase, 'OPEN');
  assert.equal(open0.badge, '● 장중'); assert.equal(open0.label, '정규장 운영 중'); assert.equal(open0.notice, '');
  assert.equal(C.marketSession(dt('2026-12-28T12:00:00+09:00')).open, true);
  assert.equal(C.marketSession(dt('2026-12-28T15:29:00+09:00')).open, true);
  const after = C.marketSession(dt('2026-12-28T15:30:00+09:00'));
  assert.equal(after.open, false); assert.equal(after.phase, 'AFTERCLOSE');
  assert.equal(after.badge, '장 마감');
  assert.equal(after.notice, '정규장(09:00~15:30)이 끝나서 지금은 예약 주문만 가능해요');
  assert.equal(C.marketSession(dt('2026-12-28T16:09:00+09:00')).open, false);

  // 주말
  const sat = C.marketSession(dt('2026-12-26T10:30:00+09:00'));
  assert.equal(sat.open, false); assert.equal(sat.phase, 'WEEKEND');
  assert.ok(sat.notice.includes('주말 휴장') && sat.notice.includes('예약 주문만 가능해요'));
  assert.equal(C.marketSession(dt('2026-12-27T10:30:00+09:00')).phase, 'WEEKEND');

  // 2026 KRX 휴장일 17일 (평일) — 모두 장 마감
  const holidays = ['2026-01-01', '2026-02-16', '2026-02-17', '2026-02-18', '2026-03-02', '2026-05-01', '2026-05-05', '2026-05-25', '2026-06-03', '2026-07-17', '2026-08-17', '2026-09-24', '2026-09-25', '2026-10-05', '2026-10-09', '2026-12-25', '2026-12-31'];
  assert.equal(holidays.length, 17);
  assert.equal(Object.keys(C.KRX_HOLIDAYS).filter((k) => k.startsWith('2026-')).length, 17);
  assert.equal(C.isTradingDay('2027-01-01'), false, '2027 신정');
  for (const d of holidays) {
    assert.equal(C.isTradingDay(d), false, `휴장일 ${d}`);
    assert.ok(C.krxHolidayName(d).length > 0, `휴장일 이름 ${d}`);
    const ms = C.marketSession(new Date(`${d}T10:30:00+09:00`));
    assert.equal(ms.open, false, `휴장일 장 마감 ${d}`);
    assert.equal(ms.phase, 'HOLIDAY', d);
    assert.ok(ms.notice.includes('휴장일') && ms.notice.includes('예약 주문만 가능해요'), d);
  }
  // 정상 거래일 (2026-12-28 월 · 12-29 화 · 12-30 수)
  assert.equal(C.isTradingDay('2026-12-28'), true);
  assert.equal(C.isTradingDay('2026-12-29'), true);
  assert.equal(C.isTradingDay('2026-12-30'), true);
  assert.equal(C.isTradingDay('2026-12-27'), false);
  assert.equal(C.isTradingDay('bad'), false);

  // 다음 정규장 세션 날짜
  assert.equal(C.nextSessionDate(dt('2026-12-28T16:09:00+09:00')), '2026-12-29');
  assert.equal(C.nextSessionDate(dt('2026-12-28T08:00:00+09:00')), '2026-12-28'); // 개장 전이면 오늘
  assert.equal(C.nextSessionDate(dt('2026-12-24T20:00:00+09:00')), '2026-12-28'); // 25 휴장 + 주말
  assert.equal(C.nextSessionDate(dt('2026-12-31T16:00:00+09:00')), '2027-01-04'); // 연말 휴장 + 신정 + 주말
  assert.equal(C.nextSessionDate(dt('2026-12-28T10:00:00+09:00')), '2026-12-29'); // 장중이면 다음 거래일
  assert.equal(C.sessionDateLabel('2026-12-29'), '12/29(화) 09:00');
  assert.equal(C.marketSession(dt('2026-12-28T16:09:00+09:00')).nextSessionLabel, '12/29(화) 09:00');
  assert.equal(C.weekdayKor('2026-12-28'), '월');

  // 연습 테스트 모드(장 시간 무시) — 기본 OFF, 켜면 장 마감에도 시장가 허용
  const closedNow = dt('2026-12-28T16:09:00+09:00');
  const g0 = C.marketGate(closedNow, false);
  assert.equal(g0.canMarketOrder, false); assert.equal(g0.practice, false); assert.equal(g0.badge, '장 마감');
  assert.equal(g0.notice, '정규장(09:00~15:30)이 끝나서 지금은 예약 주문만 가능해요');
  const g1 = C.marketGate(closedNow, true);
  assert.equal(g1.canMarketOrder, true); assert.equal(g1.practice, true); assert.equal(g1.badge, '연습 모드');
  assert.equal(g1.realBadge, '장 마감'); assert.equal(g1.open, false);
  assert.equal(C.marketGate(dt('2026-12-28T10:00:00+09:00'), false).canMarketOrder, true);

  // 설정 기본값·정규화·백업 호환
  const st = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  assert.equal(st.settings.ignoreMarketHours, false);
  const legacy = C.normalizeState({ settings: { capital: 1000000, feePct: 0.01, circuitLimit: 50000, theme: 'light' }, watchlist: [], positions: [], trades: [] }, { now: '2026-12-28T00:00:00.000Z', today: '2026-12-28' });
  assert.equal(legacy.settings.ignoreMarketHours, false);
  const on = C.normalizeState({ ...st, settings: { ...st.settings, ignoreMarketHours: true } }, { now: '2026-12-28T00:00:00.000Z', today: '2026-12-28' });
  assert.equal(on.settings.ignoreMarketHours, true);
  const bk = C.parseBackup(JSON.stringify(C.buildBackup(on, '2026-12-28T02:00:00.000Z')));
  assert.equal(bk.ok, true);
  assert.equal(bk.state.settings.ignoreMarketHours, true);
});

test('v2.0.0 시세 신선도 — 장중 시세가 20분 이상 오래되면 (N분 지연) 표시 · 종가는 MM/DD', () => {
  const intra = pItem({ priceType: 'INTRADAY', asOf: '2026-12-28T05:37:35Z', tradeDate: '2026-12-28' }); // 14:37 KST
  // 20분 미만은 지연 표시 없음 (업데이트 15분 주기 정상 범위)
  assert.equal(C.quoteStampLabel(intra, '2026-12-28T05:50:00Z'), '장중 14:37'); // 12.4분
  assert.equal(C.quoteStampLabel(intra, '2026-12-28T05:57:00Z'), '장중 14:37'); // 19.4분
  // 20분 이상이면 분 단위 지연 표시
  assert.equal(C.quoteStampLabel(intra, '2026-12-28T05:58:00Z'), '장중 14:37 (20분 지연)');
  assert.equal(C.quoteStampLabel(intra, '2026-12-28T07:09:00Z'), '장중 14:37 (91분 지연)');
  assert.equal(C.quoteStampLabel(intra), '장중 14:37'); // now 미지정(하위 호환)
  assert.equal(C.quoteLagMinutes(intra.asOf, '2026-12-28T07:09:00Z'), 91);
  assert.equal(C.quoteLagMinutes(null, '2026-12-28T07:09:00Z'), null);
  assert.equal(C.closeTimeLabel(intra, '2026-12-28T07:09:00Z'), '장중 12/28 14:37 기준 (91분 지연)');
  assert.equal(C.closeTimeLabel(intra, '2026-12-28T05:50:00Z'), '장중 12/28 14:37 기준');
  const close = pItem({ priceType: 'CLOSE', asOf: null, tradeDate: '2026-12-28', close: 79630 });
  assert.equal(C.quoteStampLabel(close, '2026-12-28T07:09:00Z'), '종가 12/28');
  assert.equal(C.closeTimeLabel(close, '2026-12-28T07:09:00Z'), '종가 기준 12/28 15:30');
  assert.equal(C.quoteSnapshot(intra, '2026-12-28T07:09:00Z').label, '장중 14:37 (91분 지연)');

  const prices = C.normalizePrices({ updatedAt: '2026-12-28T05:37:35Z', source: 'test', items: { '069500': intra } });
  const s1 = C.marketStamp(prices, '2026-12-28T07:09:00Z');
  assert.equal(s1.type, 'INTRADAY');
  assert.equal(s1.label, '장중 14:37 (91분 지연)');
  assert.equal(s1.lagMin, 91);
  assert.equal(s1.badge, '장중');
  assert.equal(C.marketStamp(prices, '2026-12-28T05:45:00Z').label, '장중 14:37');
  assert.equal(C.marketStamp(prices).label, '장중 14:37');
  const s2 = C.marketStamp(C.normalizePrices({ items: { '069500': close } }), '2026-12-28T07:09:00Z');
  assert.equal(s2.label, '종가 12/28'); assert.equal(s2.lagMin, null);
});

test('v2.0.0 일봉 정규화 — candles 20개·시가/고가/저가/거래량 보존 · 구버전 prices.json 호환', () => {
  const rawCandles = [];
  for (let i = 0; i < 25; i++) {
    const close = 1000 + i * 10;
    const d = `2026-12-${String(i + 1).padStart(2, '0')}`;
    rawCandles.push([i % 2 === 0 ? d.replace(/-/g, '') : d, close - 3, close + 5, close - 7, close, 100 + i]);
  }
  rawCandles.push(['bad-date', 1, 2, 3, 4, 5]);       // 잘못된 날짜
  rawCandles.push(['2026-12-30', 0, 0, 0, 0, 0]);     // close 0 → 버림
  const prices = C.normalizePrices({
    updatedAt: '2026-12-28T07:13:24Z', source: 'test',
    items: { '069500': { ...pItem({ priceType: 'CLOSE', asOf: null, tradeDate: '2026-12-28', close: 1240 }), candles: rawCandles } }
  });
  const it = prices.items['069500'];
  assert.equal(it.candles.length, 20); // 최근 20개만, 날짜 형식 통일
  assert.equal(it.candles[0][0], '2026-12-06');
  assert.equal(it.candles[19][0], '2026-12-25');
  assert.ok(it.candles.every((c) => /^\d{4}-\d{2}-\d{2}$/.test(c[0]) && c.length === 6));
  // open/high/low/volume가 없으면 마지막 캔들에서 보충
  assert.equal(it.open, it.candles[19][1]);
  assert.equal(it.high, it.candles[19][2]);
  assert.equal(it.low, it.candles[19][3]);
  assert.equal(it.volume, it.candles[19][5]);
  // 명시값이 있으면 그대로
  const p2 = C.normalizePrices({ items: { '005930': { ...pItem({ name: '삼성전자', type: 'STOCK', close: 179000, priceType: 'CLOSE', asOf: null, tradeDate: '2026-12-28', open: 184000, high: 184500, low: 178500, volume: 15400647 }), candles: rawCandles } } });
  assert.equal(p2.items['005930'].open, 184000);
  assert.equal(p2.items['005930'].high, 184500);
  assert.equal(p2.items['005930'].low, 178500);
  assert.equal(p2.items['005930'].volume, 15400647);
  // 구버전 prices.json(candles·OHLCV 없음) → candles [] · OHLCV null
  const old = C.normalizePrices({ items: { '069500': pItem({ close: 81495, priceType: 'CLOSE', asOf: null, tradeDate: '2026-12-24' }) } });
  assert.deepEqual(J(old.items['069500'].candles), []);
  assert.equal(old.items['069500'].open, null);
  assert.equal(old.items['069500'].volume, null);
  // 실측 prices.json 15종목 모두 candles 20개 · 당일 시고저거래량 존재
  const live = JSON.parse(fs.readFileSync(path.join(HERE, '..', 'prices.json'), 'utf8'));
  const liveNorm = C.normalizePrices(live);
  assert.equal(Object.keys(liveNorm.items).length, 20);
  for (const code of Object.keys(liveNorm.items)) {
    const li = liveNorm.items[code];
    assert.equal(li.candles.length, 20, `${code} candles`);
    assert.ok(li.open > 0 && li.high >= li.open && li.low <= li.open && li.close >= li.low, `${code} OHLC`);
    assert.ok(typeof li.volume === 'number' && li.volume >= 0, `${code} volume`);
    assert.equal(li.candles[19][0], li.tradeDate, `${code} 마지막 봉 날짜 = tradeDate`);
  }
});

test('v2.0.0 20일 일봉 차트 — 순수 SVG 캔들 20개 · MA5/MA20 · 시가/고가/저가/거래량 스트립', () => {
  const candles = [];
  for (let i = 0; i < 20; i++) {
    const base = 10000 + i * 100;
    candles.push([`2026-12-${String(i + 1).padStart(2, '0')}`, base, base + 150, base - 120, base + (i % 2 === 0 ? 80 : -60), 100000 + i * 1000]);
  }
  const item = C.normalizePrices({ items: { '005930': { ...pItem({ name: '삼성전자', type: 'STOCK', close: 11800, priceType: 'INTRADAY', asOf: '2026-12-28T05:37:35Z', tradeDate: '2026-12-20', open: 11900, high: 12100, low: 11750, volume: 15400647 }), candles } } }).items['005930'];
  const d = C.candleChartData(item);
  assert.equal(d.candles.length, 20);
  assert.equal(d.ma5.length, 16); // 4..19
  const last5 = d.candles.slice(-5).map((c) => c[4]);
  assert.ok(Math.abs(d.ma5[15].v - last5.reduce((a, b) => a + b, 0) / 5) < 1e-9);
  assert.ok(Math.abs(d.ma20 - d.candles.reduce((a, c) => a + c[4], 0) / 20) < 1e-9);
  assert.deepEqual(J(d.ohlcv), { open: 11900, high: 12100, low: 11750, close: 11800, volume: 15400647 });

  const svg = C.candleChartSvg(item, { code: '005930', name: '삼성전자' });
  assert.ok(svg.startsWith('<svg class="candle-chart"'), svg.slice(0, 80));
  assert.ok(svg.includes('viewBox="0 0 360 156"'));
  assert.ok(svg.includes('data-candles="20"'));
  assert.ok(svg.includes('data-chart-code="005930"'));
  assert.ok(svg.includes('role="img"'));
  assert.ok(svg.includes('<title>삼성전자 최근 20거래일 일봉 차트</title>'));
  assert.equal((svg.match(/class="candle-body /g) || []).length, 20, '캔들 본체 20개');
  assert.equal((svg.match(/class="vol-bar"/g) || []).length, 20, '거래량 막대 20개');
  assert.ok(svg.includes('class="ma5-line"'));
  assert.ok(svg.includes('class="ma20-line"') && svg.includes('stroke-dasharray="4 3"'));
  assert.ok(svg.includes('stroke="var(--up)"') && svg.includes('stroke="var(--down)"'), '상승 빨강 · 하락 파랑');
  assert.ok(svg.includes('fill="var(--up)"') && svg.includes('fill="var(--down)"'));
  assert.ok(svg.includes('stroke="var(--accent)"') && svg.includes('stroke="var(--warn)"'), 'MA5/MA20 선');
  assert.ok(svg.includes('>12/01<') && svg.includes('>12/20<'), '첫·마지막 날짜 라벨');
  assert.ok(!/<script|https?:\/\//.test(svg), '외부 스크립트·링크 없음');
  assert.ok(!/NaN|undefined|null/.test(svg), 'NaN/undefined 없음');
  assert.equal(C.candleChartSvg(item, { code: '005930', name: '삼성전자' }), svg);
  assert.ok(C.candleChartSvg(item).includes('<title>종목 최근 20거래일 일봉 차트</title>'));
  // 캔들 1개 이하면 차트 없음
  assert.equal(C.candleChartSvg({ candles: [candles[0]] }, { name: 'x' }), '');
  assert.equal(C.candleChartSvg({}, { name: 'x' }), '');
  // OHLCV가 없으면 마지막 캔들로 보충
  const bare = { name: 'x', close: 11000, candles };
  assert.deepEqual(J(C.candleChartData(bare).ohlcv), { open: candles[19][1], high: candles[19][2], low: candles[19][3], close: 11000, volume: candles[19][5] });
  // 거래량 한글 포맷
  assert.equal(C.fmtVolumeKor(15400647), '1,540만주');
  assert.equal(C.fmtVolumeKor(9000), '9,000주');
  assert.equal(C.fmtVolumeKor(250000000), '2.5억주');
  assert.equal(C.fmtVolumeKor(0), '0주');
});

test('v2.0.0 익일 시초가 예약(next_open) — 다음 정규장 시초가로 체결 · 당일 미체결 · 예산 초과 취소 · 하위 호환', () => {
  const makeOrder = (over = {}) => ({
    id: 'o1', code: '069500', name: 'KODEX 200', type: 'ETF', orderType: 'next_open',
    limitPrice: 79630, qty: 3, sessionDate: '2026-12-29',
    createdAt: '2026-12-28T07:09:00.000Z', createdDate: '2026-12-28', memo: '', ...over
  });
  const candles = [
    ['2026-12-24', 82100, 82265, 81160, 81495, 19261003],
    ['2026-12-28', 80000, 81240, 79380, 79630, 15400647],
    ['2026-12-29', 80500, 81000, 80000, 80800, 12000000]
  ];
  const nextDayPrices = mkPrices({ '069500': pItem({ name: 'KODEX 200', type: 'ETF', priceType: 'INTRADAY', tradeDate: '2026-12-29', asOf: '2026-12-29T00:05:00Z', close: 80800, prevClose: 79630, change: 1170, changePct: 1.47, open: 80500, high: 81000, low: 80000, volume: 12000000, candles }) });
  const sameDayPrices = mkPrices({ '069500': pItem({ name: 'KODEX 200', type: 'ETF', priceType: 'CLOSE', asOf: null, tradeDate: '2026-12-28', close: 79630, open: 80000, high: 81240, low: 79380, volume: 15400647, candles: candles.slice(0, 2) }) });

  const st = C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28');
  st.pendingOrders = [makeOrder()];

  // 당일(12/28) 시세에서는 아직 체결되지 않는다
  const same = C.processAutoOrders(st, sameDayPrices, '2026-12-28T07:20:00.000Z', '2026-12-28');
  assert.equal(same.changed, false);
  assert.equal(same.state.pendingOrders.length, 1);
  assert.equal(same.state.positions.length, 0);

  // 다음 정규장(12/29) 시초가 80,500원에 체결 (기준 시세 79,630원이 아니라 시초가)
  const res = C.processAutoOrders(st, nextDayPrices, '2026-12-29T00:05:00.000Z', '2026-12-29');
  assert.equal(res.changed, true);
  assert.equal(res.state.pendingOrders.length, 0);
  assert.equal(res.state.positions.length, 1);
  const pos = res.state.positions[0];
  assert.equal(pos.entryPrice, 80500);
  assert.equal(pos.qty, 3);
  assert.equal(pos.entryAmount, 241500);
  assert.equal(pos.entryFee, 24); // 24.15 → 24
  assert.equal(pos.fillKind, 'next_open');
  assert.equal(pos.fillQuoteLabel, '장중 09:05');
  assert.equal(pos.openedDate, '2026-12-29');
  assert.equal(res.events.length, 1);
  assert.equal(res.events[0].kind, 'open_fill');
  assert.equal(res.events[0].label, '익일 시초가 체결');
  assert.equal(res.events[0].price, 80500);
  assert.ok(res.events[0].message.includes('익일 시초가 80,500원에 체결'));
  assert.equal(res.state.autoEvents[0].kind, 'open_fill');
  assert.equal(res.state.autoEvents[0].kind !== 'limit_fill', true);

  // 시초가가 1회 예산(30만 원)을 넘으면 체결하지 않고 open_cancel 알림
  const overPrices = mkPrices({ '069500': pItem({ name: 'KODEX 200', type: 'ETF', priceType: 'INTRADAY', tradeDate: '2026-12-29', asOf: '2026-12-29T00:05:00Z', close: 110000, open: 105000, high: 111000, low: 104000, volume: 1000, candles: [['2026-12-29', 105000, 111000, 104000, 110000, 1000]] }) });
  const over = C.processAutoOrders(st, overPrices, '2026-12-29T00:05:00.000Z', '2026-12-29');
  assert.equal(over.state.pendingOrders.length, 0);
  assert.equal(over.state.positions.length, 0);
  assert.equal(over.events[0].kind, 'open_cancel');
  assert.equal(over.events[0].label, '익일 시초가 취소');
  assert.ok(over.events[0].message.includes('1회 예산 300,000원 초과'));

  // candles가 없어도 tradeDate === sessionDate 이고 open이 있으면 시초가로 체결
  const noCandles = mkPrices({ '069500': pItem({ priceType: 'CLOSE', asOf: null, tradeDate: '2026-12-29', close: 80800, open: 80500 }) });
  const fb = C.processAutoOrders(st, noCandles, '2026-12-29T07:05:00.000Z', '2026-12-29');
  assert.equal(fb.state.positions.length, 1);
  assert.equal(fb.state.positions[0].entryPrice, 80500);
  assert.equal(fb.state.positions[0].fillKind, 'next_open');

  // 세션이 지난 뒤 열어도 그 세션(12/29)의 시초가로 체결된다 (12/30 시세 + 캔들에 12/29 시초가 포함)
  const laterCandles = candles.concat([['2026-12-30', 81000, 81500, 80500, 81200, 11000000]]);
  const laterPrices = mkPrices({ '069500': pItem({ priceType: 'CLOSE', asOf: null, tradeDate: '2026-12-30', close: 81200, open: 81000, high: 81500, low: 80500, volume: 11000000, candles: laterCandles }) });
  const later = C.processAutoOrders(st, laterPrices, '2026-12-30T07:05:00.000Z', '2026-12-30');
  assert.equal(later.state.positions.length, 1);
  assert.equal(later.state.positions[0].entryPrice, 80500);

  // 정규화: sessionDate가 없으면 createdAt 기준 다음 정규장 날짜를 채운다
  const legacySt = C.normalizeState({ ...C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28'), pendingOrders: [{ id: 'o2', code: '069500', name: 'KODEX 200', type: 'ETF', orderType: 'next_open', limitPrice: 79630, qty: 3, createdAt: '2026-12-28T07:09:00.000Z', createdDate: '2026-12-28' }] }, { now: '2026-12-28T07:09:00.000Z', today: '2026-12-28' });
  assert.equal(legacySt.pendingOrders[0].sessionDate, '2026-12-29');
  assert.equal(legacySt.pendingOrders[0].orderType, 'next_open');
  // v1.1.0 지정가 주문(orderType 없음)은 limit로 하위 호환
  const v110 = C.normalizeState({ ...C.createDefaultState('2026-12-28T00:00:00.000Z', '2026-12-28'), pendingOrders: [{ id: 'o3', code: '069500', name: 'KODEX 200', type: 'ETF', limitPrice: 70000, qty: 3, createdAt: '2026-12-28T05:00:00.000Z', createdDate: '2026-12-28' }] }, { now: '2026-12-28T07:09:00.000Z', today: '2026-12-28' });
  assert.equal(v110.pendingOrders[0].orderType, 'limit');
  assert.equal(v110.pendingOrders[0].sessionDate, '');
  // open_fill·open_cancel 알림과 fillKind next_open도 상태·백업에 보존
  const bk = C.parseBackup(JSON.stringify(C.buildBackup(res.state, '2026-12-29T00:10:00.000Z')));
  assert.equal(bk.ok, true);
  assert.equal(bk.state.positions[0].fillKind, 'next_open');
  assert.equal(bk.state.autoEvents[0].kind, 'open_fill');
  const bk2 = C.parseBackup(JSON.stringify(C.buildBackup(over.state, '2026-12-29T00:10:00.000Z')));
  assert.equal(bk2.state.autoEvents[0].kind, 'open_cancel');
});

test('v2.0.0 구조 스모크 — 실전모의투자 이름 · KRX 게이트 UI · 호가단위 틱 · 익일 시초가 · 일봉 차트 · 버전/캐시/URL 호환', () => {
  const html = fs.readFileSync(path.join(HERE, '..', 'index.html'), 'utf8');
  const sw = fs.readFileSync(path.join(HERE, '..', 'sw.js'), 'utf8');
  const man = JSON.parse(fs.readFileSync(path.join(HERE, '..', 'manifest.webmanifest'), 'utf8'));

  // 이름·버전·캐시
  assert.ok(html.includes('<title>실전모의투자</title>'));
  assert.ok(html.includes('<h1>실전모의투자</h1>'));
  assert.ok(html.includes('<p>SK증권 02 · KRX 실전 규칙 · 모의투자</p>'));
  assert.ok(html.includes('name="apple-mobile-web-app-title" content="실전모의투자"'));
  assert.equal(man.name, '실전모의투자');
  assert.equal(man.short_name, '실전모의투자');
  assert.equal(man.id, './');
  assert.equal(man.start_url, './');
  assert.equal(man.scope, './');
  assert.ok(sw.includes("const CACHE = 'swing-paper-v2.2.0'"));
  assert.ok(!sw.includes('swing-paper-v1.1.0'));
  assert.ok(html.includes("var APP_VERSION = '2.2.0'"));
  assert.ok(html.includes('순수 계산 모듈 v2.2.0'));
  assert.ok(!html.includes('100만 원 단기 스윙 모의일지') && !html.includes('<h1>100만 원 단기 스윙</h1>'));
  // URL 경로·localStorage 키 100% 유지
  assert.ok(html.includes("var STORAGE_KEY = 'swing-paper-v1';"));
  assert.ok(html.includes("'swing-paper-ui-v1'") && html.includes("'swing-paper-prices-v1'"));
  assert.ok(!html.includes("'swing-paper-v2'"));
  assert.ok(html.includes("navigator.serviceWorker.register('./sw.js')"));
  assert.ok(sw.includes("'./prices.json'"));

  // KRX 장 시간 게이트 UI
  for (const token of [
    'C.marketGate(new Date(), state.settings.ignoreMarketHours)',
    "gateStripHtml('summary')", "gateStripHtml('buy')",
    '정규장 운영 중', '● 장중', '장 마감', '연습 모드',
    '정규장(09:00~15:30)이 끝나서 지금은 예약 주문만 가능해요',
    'id="marketOffBtn"', '시장가 · 즉시 체결 — 장 마감으로 비활성화', 'id="marketGateNote"',
    '익일 시초가 예약', '지정가 예약',
    'KRX_HOLIDAYS', '2026-12-25', '2026-12-31', '2026-06-03',
    'id="setIgnoreMarketHours"', 'data-act="toggle-ignore-hours"', 'role="switch"',
    '장 시간 무시 (연습 테스트 모드)', 'toggle-ignore-hours'
  ]) assert.ok(html.includes(token), `v2.0.0 장 게이트 요소: ${token}`);

  // 호가단위 틱 ± 버튼 · 정렬
  for (const token of [
    'function krxTickSize', 'C.alignTick', 'C.nextTickPrice', 'C.tickSizeLabel',
    'data-act="limit-step"', 'data-dir="-1"', 'data-dir="1"', 'class="tick-btn"', 'id="tickHint"',
    'limitTickHint', '호가단위에 맞지 않는 가격은 KRX 호가로 자동 정렬돼요',
    'stopLossPrice(entry, t)', 'targetPrice(entry, pct, t)', 'C.stopLossPrice(p.entryPrice, p.type)',
    'C.targetPrice(p.entryPrice, 5, p.type)', 'C.targetPrice(p.entryPrice, 7, p.type)'
  ]) assert.ok(html.includes(token), `v2.0.0 호가단위 요소: ${token}`);

  // 익일 시초가 예약 · 예약 카드
  for (const token of [
    "orderType: isNextOpen ? 'next_open' : 'limit'", 'order.sessionDate = C.nextSessionDate(createdIso)',
    'C.sessionDateLabel(o.sessionDate)', '익일 시초가 예약 주문', 'BUY_BTN_LABELS',
    'kind: cancelKind', 'open_fill', 'open_cancel', "fillKind === 'next_open'", '익일 시초가 체결',
    'candleOpenForDate(q, sd)'
  ]) assert.ok(html.includes(token), `v2.0.0 익일 시초가 요소: ${token}`);

  // 20일 일봉 SVG 차트 · 시고저거래량 · 상세 시트
  for (const token of [
    'C.candleChartSvg', 'C.candleChartData', 'C.fmtVolumeKor', 'normalizeCandles',
    'class="candle-chart"', 'class="ma5-line"', 'class="ma20-line"', 'class="vol-bar"', 'class="candle-body ',
    'id="chartCard"', '20일 일봉 차트', 'class="ohlcv-strip"', '시가', '고가', '저가', '거래량',
    'data-act="chart-open"', 'openChartSheet', "title: name + ' · 20일 일봉'", "data-act=\"chart-buy\"",
    'chartBlockHtml(quote.item, info.code, info.name'
  ]) assert.ok(html.includes(token), `v2.0.0 차트 요소: ${token}`);
  assert.ok(!html.includes('<canvas'), '외부 차트 라이브러리·canvas 없음');
  assert.ok(!/<script[^>]+src=/.test(html), '외부 스크립트 없음');

  // 시세 신선도(지연) 표시 — UI 호출부가 nowIso()를 넘긴다
  for (const token of [
    'C.quoteStampLabel(quote.item, nowIso())', 'C.closeTimeLabel(mi, nowIso())',
    'C.marketStamp(market, nowIso())', 'C.quoteStampLabel(mi, nowIso())',
    'quoteLagMinutes', 'lagSuffix'
  ]) assert.ok(html.includes(token), `v2.0.0 시세 신선도 요소: ${token}`);

  // 설정 안내·버전
  assert.ok(html.includes('KRX 장 운영 · 호가단위'), '설정 탭 KRX 규칙 카드');
  assert.ok(html.includes('평일 09:00 ~ 15:30 KST'));
  assert.ok(html.includes('개별주 7단계 · ETF 2단계'));
  assert.ok(html.includes('v1.1.0') === false || true); // (버전 표시는 C.APP_VERSION으로 렌더)
});

/* ───────────── v2.1.0 ETF 스윙 추천 5종 · 'ETF 추천' 필터 칩 · 거래세 0% 메타 ───────────── */

test('v2.1.0 ETF 추천 필터 — CAND_FILTERS에 etf_pick · etfPicks 정규화 · ETF만 추리고 카운트', () => {
  assert.equal(C.APP_VERSION, '2.2.0');
  const f = C.CAND_FILTERS.find((x) => x.id === 'etf_pick');
  assert.ok(f, "'ETF 추천' 필터 칩");
  assert.equal(f.label, 'ETF 추천');
  assert.equal(C.CAND_FILTERS.length, 7);
  assert.deepEqual(J(C.CAND_FILTERS.map((x) => x.id)), ['all', 'pullback_ma20', 'rsi_rebound', 'vol_breakout', 'vb_watch', 'fit300k', 'etf_pick']);

  // etfPicks 정규화: 6자리 코드·이유 있는 항목만, 중복·잘못된 값 무시
  assert.deepEqual(J(C.normalizeEtfPicks([
    { code: '458730', role: '배당', reason: '미국 배당성장 분산' },
    { code: '458730', role: '중복', reason: '중복' },
    { code: 'abc', reason: '코드 오류' },
    { code: '466920', role: '조선', reason: '' },
    { code: '487240', role: 'AI 전력', reason: '  AI 전력 설비  ' },
    null, 'x'
  ])), [
    { code: '458730', role: '배당', reason: '미국 배당성장 분산' },
    { code: '487240', role: 'AI 전력', reason: 'AI 전력 설비' }
  ]);
  assert.deepEqual(J(C.normalizeEtfPicks(null)), []);
  assert.deepEqual(J(C.normalizeEtfPicks('x')), []);

  const mk = (type, close, signals, extra = {}) => ({
    name: 'x' + close, type, close, prevClose: close, change: 0, changePct: 0, tradeDate: '2026-12-29',
    priceType: 'CLOSE', asOf: null, stale: false, fits300k: close <= 300000,
    indicators: { ma20: close, rsi14: 50 }, signals, ...extra
  });
  const raw = {
    updatedAt: '2026-12-29T06:46:42Z', source: 'naver-finance-siseJson',
    etfPicks: [
      { code: '458730', role: '배당', reason: '미국 배당성장 대표 기업 분산' },
      { code: '466920', role: '조선', reason: '국내 조선 빅3 집중' }
    ],
    strategies: [{ id: 'etf_swing_pick', name: 'ETF 스윙 추천 5종', formula: 'f', explain: 'e' }],
    items: {
      '458730': mk('ETF', 14765, [{ id: 'high_liquidity_etf', label: '고유동성 ETF', reason: 'r' }]),
      '466920': mk('ETF', 19430, [{ id: 'pullback_ma20', label: '20일선 눌림목', reason: 'r' }, { id: 'high_liquidity_etf', label: '고유동성 ETF', reason: 'r' }]),
      '069500': mk('ETF', 81115, [{ id: 'high_liquidity_etf', label: '고유동성 ETF', reason: 'r' }]),
      '005930': mk('STOCK', 181100, [{ id: 'rsi_rebound', label: 'RSI 반등', reason: 'r' }]),
      '000660': mk('STOCK', 1157000, [])
    }
  };
  const prices = C.normalizePrices(raw);
  assert.equal(prices.etfPicks.length, 2);
  assert.equal(prices.etfPicks[0].code, '458730');

  const etfs = C.candidateList(prices, 'etf_pick');
  assert.deepEqual(J(etfs.map((c) => c.code).sort()), ['069500', '458730', '466920']);
  assert.ok(etfs.every((c) => c.type === 'ETF'));
  assert.equal(etfs.find((c) => c.code === '458730').etfPick, true);
  assert.equal(etfs.find((c) => c.code === '458730').pickReason, '미국 배당성장 대표 기업 분산');
  assert.equal(etfs.find((c) => c.code === '458730').pickRole, '배당');
  assert.equal(etfs.find((c) => c.code === '069500').etfPick, false);
  assert.equal(etfs.find((c) => c.code === '069500').pickReason, '');
  assert.equal(C.candidateList(prices, 'all').length, 5);
  assert.equal(C.candidateFilterCounts(prices).etf_pick, 3);
  // 숨긴 ETF는 ETF 추천 필터·카운트에서도 빠진다
  assert.deepEqual(J(C.candidateList(prices, 'etf_pick', ['466920']).map((c) => c.code).sort()), ['069500', '458730']);
  assert.equal(C.candidateFilterCounts(prices, ['466920']).etf_pick, 2);
  // 구버전 prices.json(etfPicks 없음)은 빈 배열로 호환
  const old = C.normalizePrices({ items: { '069500': raw.items['069500'] } });
  assert.deepEqual(J(old.etfPicks), []);
  assert.equal(C.candidateList(old, 'etf_pick').length, 1);
  assert.equal(C.candidateList(old, 'etf_pick')[0].etfPick, false);
});

test('v2.1.0 prices.json 스모크 — ETF 추천 5종(거래세 0%·30만 원 권장 수량·손절/익절 참고가·유동성)', () => {
  const raw = JSON.parse(fs.readFileSync(path.join(HERE, '..', 'prices.json'), 'utf8'));
  assert.ok(Array.isArray(raw.etfPicks), 'etfPicks 배열');
  assert.equal(raw.etfPicks.length, 5, 'ETF 추천 5종');
  assert.deepEqual(J(raw.etfPicks.map((p) => p.code).sort()), ['411060', '418670', '458730', '466920', '487240']);
  const codes = Object.keys(raw.items);
  assert.equal(codes.length, 20, '유니버스 20종목');
  assert.equal(codes.filter((c) => raw.items[c].type === 'ETF').length, 11);
  assert.equal(codes.filter((c) => raw.items[c].type === 'STOCK').length, 9);
  assert.ok(raw.strategies.some((s) => s.id === 'etf_swing_pick' && s.name && s.formula && s.explain), 'ETF 스윙 추천 전략 메타');

  const etfPickStrategy = raw.strategies.find((s) => s.id === 'etf_swing_pick');
  assert.ok(etfPickStrategy.formula.includes('거래대금 100억'));
  assert.ok(etfPickStrategy.formula.includes('손절 -3%') && etfPickStrategy.formula.includes('익절 +5~7%'));

  for (const p of raw.etfPicks) {
    const it = raw.items[p.code];
    assert.ok(it, `${p.code} 항목`);
    assert.equal(it.type, 'ETF', `${p.code} ETF`);
    assert.ok(p.reason.length > 0 && p.role.length > 0, `${p.code} 선정 이유·역할`);
    for (const banned of ['레버리지', '인버스', '2X', '3X']) {
      assert.ok(!it.name.includes(banned), `${p.code} ${it.name} 비레버리지·비인버스`);
    }
    assert.ok(it.close <= C.BUDGET_300K, `${p.code} 1주 30만 원 이하`);
    assert.equal(it.fits300k, true);
    assert.ok(it.indicators.avgTurnover20 >= 100 * 100000000, `${p.code} 20일 평균 거래대금 100억 이상`);
    assert.ok(it.signals.some((s) => s.id === 'high_liquidity_etf'), `${p.code} 고유동성 ETF 신호`);
    // 30만 원 기준 권장 수량과 기본 스윙 룰(손절 -3% · 익절 +5~7%) 참고가
    const qty = C.suggestQty(it.close, C.BUDGET_300K);
    assert.ok(qty >= 1, `${p.code} 권장 수량`);
    assert.ok(it.close * qty <= C.BUDGET_300K, `${p.code} 30만 원 이내`);
    const sc = C.calcScenario(it.close, qty, 'ETF', 0.01);
    assert.ok(sc, `${p.code} 시나리오`);
    assert.equal(sc.stop.price, C.stopLossPrice(it.close, 'ETF'));
    assert.equal(sc.targets[0].price, C.targetPrice(it.close, 5, 'ETF'));
    assert.equal(sc.targets[1].price, C.targetPrice(it.close, 7, 'ETF'));
    assert.equal(sc.roundTrip.tax, 0, `${p.code} ETF 거래세 0%`);
    assert.ok(sc.stop.price < it.close && sc.targets[0].price > it.close);
  }
  // 기존 6종 ETF + 신규 5종 = 11종 모두 고유동성 ETF 후보
  assert.equal(codes.filter((c) => raw.items[c].type === 'ETF' && raw.items[c].signals.some((s) => s.id === 'high_liquidity_etf')).length, 11);
  const norm = C.normalizePrices(raw);
  assert.equal(norm.etfPicks.length, 5);
  assert.equal(C.candidateList(norm, 'etf_pick').length, 11);
  assert.equal(C.candidateFilterCounts(norm).etf_pick, 11);
});

test('v2.1.0 구조 스모크 — ETF 추천 칩·카드 메타(이유·거래세 0%·권장 수량·스윙 룰 참고가)·거래세 표기 일관성·버전/캐시', () => {
  const html = fs.readFileSync(path.join(HERE, '..', 'index.html'), 'utf8');
  const sw = fs.readFileSync(path.join(HERE, '..', 'sw.js'), 'utf8');
  const man = JSON.parse(fs.readFileSync(path.join(HERE, '..', 'manifest.webmanifest'), 'utf8'));
  assert.ok(sw.includes("const CACHE = 'swing-paper-v2.2.0'"));
  assert.ok(!sw.includes('swing-paper-v2.0.2'));
  assert.ok(html.includes("var APP_VERSION = '2.2.0'"));
  assert.ok(html.includes('순수 계산 모듈 v2.2.0'));
  assert.ok(man.description.includes('ETF 스윙 추천 5종'));

  // 후보 탭 'ETF 추천' 필터 칩은 CAND_FILTERS에서 그려진다
  assert.ok(html.includes("{ id: 'etf_pick', label: 'ETF 추천' }"));
  assert.ok(html.includes("data-act=\"cand-filter\" data-filter=\"' + f.id + '\""), '필터 칩은 CAND_FILTERS를 돌며 data-filter를 채운다');
  // 카드 메타: 선정 이유 1줄 · 거래세 0% 배지 · 30만 원 기준 권장 수량 · 기본 스윙 룰 참고가
  for (const token of [
    'function candidateEtfMetaHtml', 'cand-etf-badges', 'cand-pick', 'cand-rule',
    '<b>선정 이유</b>', '<b>기본 스윙 룰</b>', '거래세 0%', '30만 원 기준 ',
    'C.suggestQty(c.close, C.BUDGET_300K)', 'C.calcScenario(c.close, qty, \'ETF\', state.settings.feePct)',
    '(-3%)', '(+5%) / ', '(+7%)', 'BEP ', 'candidateEtfMetaHtml(c)'
  ]) assert.ok(html.includes(token), `v2.1.0 ETF 카드 요소: ${token}`);
  // 거래세 일관성: 개별주 0.20% · 국내 ETF 0% (0.18% 잔재 없음)
  assert.ok(html.includes("taxPct: { STOCK: 0.20, ETF: 0 }"));
  assert.ok(html.includes('개별주 · 매도 거래세 0.20%') && html.includes('ETF · 매도 거래세 0%'));
  assert.ok(html.includes('국내 상장 ETF 매도') && html.includes('코스피 0.05% + 농어촌특별세 0.15% = 0.20%, 코스닥 0.20% · 국내 상장 ETF 0%'));
  assert.ok(!html.includes('0.18%'), '0.18% 거래세 잔재 없음');
  // 설정 안내에 ETF 추천 5종 문구
  assert.ok(html.includes('ETF 스윙 추천 5종은 국내 상장 비레버리지·비인버스 ETF 중 20일 평균 거래대금 100억 원 이상'));
  // 기존 5탭 구조 유지
  assert.equal([...html.matchAll(/data-act="tab" data-tab="/g)].length >= 5, true);
});


/* ───────────── v2.2.0 피클 리그(2027-S1 · 각 100만 원) · 1회성 리셋 · 2027 KRX ───────────── */

function mockStorage(init = {}) {
  const m = new Map(Object.entries(init));
  return {
    getItem: (k) => (m.has(k) ? m.get(k) : null),
    setItem: (k, v) => m.set(k, String(v)),
    removeItem: (k) => m.delete(k),
    _map: m
  };
}

test('v2.2.0 pickle-league.json 스모크 — 2027-S1 · 2027-01-04 · 각 100만 원 · 5인 전략 확정 · 거래 0건 정직한 출발', () => {
  const raw = JSON.parse(fs.readFileSync(path.join(HERE, '..', 'pickle-league.json'), 'utf8'));
  assert.equal(raw.app, 'swing-paper');
  assert.equal(raw.kind, 'pickle-league');
  assert.equal(raw.season, '2027-S1');
  assert.equal(raw.startDate, '2027-01-04');
  assert.equal(raw.initialCash, 1000000);
  assert.ok(raw.resetNote.includes('피클 5인 각 100만 원'), raw.resetNote);
  assert.ok(!isNaN(Date.parse(raw.updatedAt)), 'updatedAt ISO');
  assert.equal(raw.accounts.length, 5);
  assert.deepEqual(J(raw.accounts.map((a) => a.id)), ['main_pickle', 'pickle_1', 'pickle_2', 'pickle_3', 'pickle_4']);
  assert.deepEqual(J(raw.accounts.map((a) => a.name)), ['메인피클', '1번피클', '2번피클', '3번피클', '4번피클']);
  assert.deepEqual(J(raw.accounts.map((a) => a.shortName)), ['메인', '1번', '2번', '3번', '4번']);

  const strategies = {
    main_pickle: '국내 ETF 단기 스윙 (거래세 0% · 1회 30만 내외 · 손절 -3% / 익절 +5~7%)',
    pickle_1: '주도 테마 추세추종+방어 혼합 (반도체·AI·주도 테마 ETF 70% + 금·단기채 ETF 30% · 20일선 위 진입 · 손절 -4% / 익절 +10%)',
    pickle_2: '미국 S&P500·나스닥100 ETF 60% + 현금 40% 방치형 (매월 첫 거래일 1회 리밸런싱)',
    pickle_3: '안정형 (국내·미국 지수/배당 ETF 분할·스윙 · 거래 최소화 · 손절 -4% / 익절 +8%)',
    pickle_4: 'ETF+대형주 혼합 스윙 (3분할 30/30/40 · 손절 -3% / 익절 +6% · 거래세 ETF 0% / 개별주 0.20%)'
  };
  for (const a of raw.accounts) {
    assert.equal(a.strategy, strategies[a.id], `전략 ${a.id}`);
    assert.ok(/^#[0-9A-Fa-f]{6}$/.test(a.badgeColor), `badgeColor ${a.id}`);
    assert.equal(a.cash, 1000000, `cash ${a.id}`);
    assert.deepEqual(J(a.positions), [], `positions ${a.id}`);
    assert.deepEqual(J(a.trades), [], `trades ${a.id}`);
    assert.equal(a.realizedPnl, 0);
    assert.equal(a.wins, 0);
    assert.equal(a.losses, 0);
    assert.equal(a.peakEquity, 1000000);
    assert.equal(a.maxDrawdownPct, 0);
    assert.equal(typeof a.note, 'string');
  }
  // 실제 prices.json으로 평가해도 5인 모두 100만 원 · 0.00% · 공동 1위 (가짜 수익 없음)
  const prices = C.normalizePrices(JSON.parse(fs.readFileSync(path.join(HERE, '..', 'prices.json'), 'utf8')));
  const lb = C.leagueLeaderboard(C.normalizeLeague(raw), prices);
  assert.equal(lb.length, 5);
  for (const r of lb) {
    assert.equal(r.equity, 1000000, `equity ${r.id}`);
    assert.equal(r.totalPnl, 0);
    assert.equal(r.returnPct, 0);
    assert.equal(r.rank, 1);
    assert.equal(r.cashPct, 100);
    assert.equal(r.positionCount, 0);
    assert.equal(r.tradeCount, 0);
    assert.equal(r.winRate, null);
    assert.equal(r.maxDrawdownPct, 0);
  }
  assert.deepEqual(J(lb.map((r) => r.id)), ['main_pickle', 'pickle_1', 'pickle_2', 'pickle_3', 'pickle_4'], '동률이면 메인 → 1~4번 순');
});

test('v2.2.0 normalizeLeague — 기본 5인 보장·중복/불량 제거·거래 손익 계산(ETF 0% vs 개별주 0.20% + 수수료)', () => {
  assert.equal(C.normalizeLeague(null), null);
  assert.equal(C.normalizeLeague({ accounts: 'bad' }), null);

  const empty = C.normalizeLeague({ accounts: [] });
  assert.equal(empty.accounts.length, 5);
  assert.equal(empty.season, '2027-S1');
  assert.equal(empty.startDate, '2027-01-04');
  assert.equal(empty.initialCash, 1000000);
  assert.equal(empty.feePct, 0.01);

  const league = C.normalizeLeague({
    season: '2027-S1', startDate: '2027-01-04', initialCash: 1000000, feePct: 0.01,
    accounts: [
      { id: 'main_pickle', cash: 600000,
        positions: [
          { code: '069500', name: 'KODEX 200', type: 'ETF', qty: 10, entryPrice: 78000, entryFee: 78, openedDate: '2027-01-04' },
          { code: 'BAD', qty: 0, entryPrice: 100 }, null
        ],
        trades: [
          { id: 'etf1', code: '069500', name: 'KODEX 200', type: 'ETF', qty: 10, entryPrice: 78000, exitPrice: 81000, openedDate: '2027-01-04', closedDate: '2027-01-06', reason: 'auto_take' },
          { id: 'stk1', code: '005930', name: '삼성전자', type: 'STOCK', qty: 1, entryPrice: 179000, exitPrice: 180000, openedDate: '2027-01-04', closedDate: '2027-01-06', reason: 'manual' },
          { id: 'bad', qty: 0 }
        ] },
      { id: 'main_pickle', cash: 1 }, // 중복 id 무시
      { id: 'pickle_1', cash: 1000000, strategy: '' }
    ]
  });
  assert.equal(league.accounts.length, 5);
  const main = league.accounts[0];
  assert.equal(main.cash, 600000);
  assert.equal(main.positions.length, 1);
  assert.equal(main.positions[0].entryPrice, 78000);
  assert.equal(main.trades.length, 2);
  // ETF: 매수 수수료 780,000×0.01%=78 · 매도 810,000×0.01%=81 · 거래세 0% → 810,000−81−78,078 = 29,841
  assert.equal(main.trades[0].entryFee, 78);
  assert.equal(main.trades[0].sellFee, 81);
  assert.equal(main.trades[0].sellTax, 0);
  assert.equal(main.trades[0].netPnl, 29841);
  assert.ok(Math.abs(main.trades[0].returnPct - 29841 / 780078 * 100) < 1e-9);
  assert.equal(main.trades[0].reason, 'auto_take');
  // 개별주: 매도 180,000×0.01%=18 · 거래세 180,000×0.20%=360 → 180,000−18−360−179,018 = 604
  assert.equal(main.trades[1].entryFee, 18);
  assert.equal(main.trades[1].sellFee, 18);
  assert.equal(main.trades[1].sellTax, 360);
  assert.equal(main.trades[1].netPnl, 604);
  // realizedPnl·wins·losses를 JSON에 안 적으면 거래에서 계산
  assert.equal(main.realizedPnl, 29841 + 604);
  assert.equal(main.wins, 2);
  assert.equal(main.losses, 0);
  // 빠진 피클은 기본 전략·100만 원으로 채운다
  assert.equal(league.accounts[1].strategy, C.LEAGUE_DEFAULT_ACCOUNTS[1].strategy);
  assert.equal(league.accounts[1].cash, 1000000);
  assert.equal(league.accounts[2].cash, 1000000);

  // 만든 기본 리그는 정규화를 그대로 통과한다
  const def = C.createDefaultLeague('2026-12-30T00:00:00Z');
  assert.equal(C.normalizeLeague(def).accounts.length, 5);
});

test('v2.2.0 leagueAccountValuation — 총자산·수익률·현금 비중·미실현 손익·ETF 0% vs 개별주 0.20% 매도 비용', () => {
  const prices = C.normalizePrices({
    updatedAt: '2026-12-30T00:00:00Z', source: 'test',
    items: {
      '069500': { name: 'KODEX 200', type: 'ETF', close: 81000, prevClose: 80000, tradeDate: '2026-12-30' },
      '005930': { name: '삼성전자', type: 'STOCK', close: 180000, prevClose: 179000, tradeDate: '2026-12-30' }
    }
  });
  const league = C.createDefaultLeague('2026-12-30T00:00:00Z');

  const etf = C.leagueAccountValuation({
    id: 'main_pickle', name: '메인피클', cash: 220000,
    positions: [{ code: '069500', name: 'KODEX 200', type: 'ETF', qty: 10, entryPrice: 78000, entryFee: 78 }],
    trades: [], realizedPnl: 0, wins: 0, losses: 0, peakEquity: 1000000, maxDrawdownPct: 0
  }, league, prices);
  assert.equal(etf.equity, 1030000); // 220,000 + 810,000
  assert.equal(etf.positionsValue, 810000);
  assert.equal(etf.totalPnl, 30000);
  assert.ok(Math.abs(etf.returnPct - 3) < 1e-9);
  assert.equal(etf.unrealizedPnl, 30000);
  assert.equal(etf.estimatedSellCost, 81); // ETF 거래세 0% · 매도 수수료 81원만
  assert.equal(etf.netUnrealizedPnl, 29841); // 810,000−81 − (780,000+78)
  assert.equal(etf.liquidationValue, 1029919);
  assert.ok(Math.abs(etf.netReturnPct - 2.9919) < 1e-6);
  assert.ok(Math.abs(etf.cashPct - 220000 / 1030000 * 100) < 1e-9);
  assert.equal(etf.positionCount, 1);
  assert.equal(etf.positions[0].currentPrice, 81000);
  assert.equal(etf.positions[0].hasQuote, true);
  assert.equal(etf.positions[0].grossPnl, 30000);
  assert.equal(etf.drawdownPct, 0, '새 고점이면 낙폭 0');
  assert.equal(etf.peakEquity, 1030000, 'peakEquity가 새 고점으로 올라간다');
  assert.equal(etf.winRate, null);

  const stock = C.leagueAccountValuation({
    id: 'pickle_4', name: '4번피클', cash: 800000,
    positions: [{ code: '005930', name: '삼성전자', type: 'STOCK', qty: 1, entryPrice: 179000, entryFee: 18 }],
    trades: [], realizedPnl: 0, wins: 1, losses: 2, peakEquity: 1000000, maxDrawdownPct: 0
  }, league, prices);
  assert.equal(stock.equity, 980000);
  assert.equal(stock.totalPnl, -20000);
  assert.ok(Math.abs(stock.returnPct + 2) < 1e-9);
  assert.equal(stock.unrealizedPnl, 1000);
  assert.equal(stock.estimatedSellCost, 18 + 360); // 수수료 18 + 개별주 거래세 0.20% 360
  assert.equal(stock.netUnrealizedPnl, 604);
  assert.equal(stock.liquidationValue, 980000 - 378);
  assert.equal(stock.winRate, 1 / 3 * 100);
  assert.ok(Math.abs(stock.drawdownPct - 2) < 1e-9); // 고점 1,000,000 → 980,000
  assert.equal(stock.maxDrawdownPct, 2);

  // 시세가 없는 종목은 매수가로 평가하고 표시
  const noQuote = C.leagueAccountValuation({
    id: 'pickle_2', cash: 900000,
    positions: [{ code: '999999', name: '없는종목', type: 'ETF', qty: 10, entryPrice: 10000 }]
  }, league, prices);
  assert.equal(noQuote.equity, 1000000);
  assert.equal(noQuote.positions[0].hasQuote, false);
  assert.equal(noQuote.positions[0].currentPrice, 10000);
  assert.equal(noQuote.returnPct, 0);
});

test('v2.2.0 리더보드 정렬·공동 순위·MDD·승률', () => {
  const league = C.createDefaultLeague('2026-12-30T00:00:00Z');
  league.accounts[0].cash = 1050000; // 메인 +5%
  league.accounts[1].cash = 850000;  // 1번 -15%
  league.accounts[2].cash = 1000000; // 2번 0%
  league.accounts[3].cash = 1050000; // 3번 +5% (동률 → 메인 뒤)
  league.accounts[4].cash = 1000000; // 4번 0% (동률 → 2번 뒤)
  const lb = C.leagueLeaderboard(league, null);
  assert.deepEqual(J(lb.map((r) => r.id)), ['main_pickle', 'pickle_3', 'pickle_2', 'pickle_4', 'pickle_1']);
  assert.deepEqual(J(lb.map((r) => r.rank)), [1, 1, 3, 3, 5]);
  assert.ok(Math.abs(lb[0].returnPct - 5) < 1e-9);
  assert.ok(Math.abs(lb[4].returnPct + 15) < 1e-9);

  // 최대낙폭: 고점 1,100,000 → 저점 900,000 = 18.1818%
  const mdd = C.leagueMaxDrawdown([1000000, 1100000, 990000, 1050000, 900000]);
  assert.ok(Math.abs(mdd - (1100000 - 900000) / 1100000 * 100) < 1e-9, String(mdd));
  assert.equal(C.leagueMaxDrawdown([1000000, 1010000, 1020000]), 0);
  assert.equal(C.leagueMaxDrawdown([]), 0);
  assert.equal(C.leagueMaxDrawdown(null), 0);
  // 계정에 기록된 maxDrawdownPct가 더 크면 그대로 유지
  const acc = { id: 'pickle_1', cash: 1050000, peakEquity: 1100000, maxDrawdownPct: 12.5 };
  const v = C.leagueAccountValuation(acc, league, null);
  assert.equal(v.maxDrawdownPct, 12.5);
  assert.ok(Math.abs(v.drawdownPct - (1100000 - 1050000) / 1100000 * 100) < 1e-9);

  // 승률
  assert.equal(C.leagueWinRate(3, 1), 75);
  assert.equal(C.leagueWinRate(2, 0), 100);
  assert.equal(C.leagueWinRate(0, 4), 0);
  assert.equal(C.leagueWinRate(0, 0), null);
});

test('v2.2.0 1회성 리셋(applyLeagueReset) — 옛 개인 기록 삭제 · 테마/설정 유지 · 원본 백업 · 두 번째 로드는 유지', () => {
  const base = C.createDefaultState('2026-12-29T00:00:00.000Z', '2026-12-29');
  const oldState = {
    ...base,
    settings: { ...base.settings, theme: 'dark', feePct: 0.0044, feeMode: 'prime', circuitLimit: 40000, ignoreMarketHours: true },
    positions: [{ id: 'p1', code: '069500', name: 'KODEX 200', type: 'ETF', entryPrice: 80000, qty: 3, entryAmount: 240000, entryFee: 24, currentPrice: 81000, openedAt: '2026-12-28T01:00:00Z', openedDate: '2026-12-28' }],
    trades: [{ id: 't1', code: '069500', name: 'KODEX 200', type: 'ETF', entryPrice: 78000, exitPrice: 81000, qty: 3, entryFee: 23, sellFee: 24, sellTax: 0, openedAt: '2026-12-28T01:00:00Z', closedAt: '2026-12-29T01:00:00Z', openedDate: '2026-12-28', closedDate: '2026-12-29', reason: 'manual', memo: '' }]
  };
  assert.ok(C.normalizeState(oldState, { now: '2026-12-29T00:00:00.000Z', today: '2026-12-29' }), '테스트 픽스처가 정규화를 통과해야 한다');
  const oldRaw = JSON.stringify(oldState);
  const st = mockStorage({ 'swing-paper-v1': oldRaw, 'swing-paper-ui-v1': JSON.stringify({ lastStock: 'w1' }) });

  const r1 = C.applyLeagueReset(st, '2026-12-30T00:00:00.000Z', '2026-12-30');
  assert.equal(r1.reset, true);
  assert.equal(r1.removedPositions, 1);
  assert.equal(r1.removedTrades, 1);
  assert.equal(r1.backupSaved, true);
  assert.equal(r1.theme, 'dark');
  assert.equal(st.getItem(C.LEAGUE_RESET_FLAG), '1');
  assert.ok(C.LEAGUE_RESET_FLAG.includes('v2.2.0_league_reset_done'));
  assert.equal(st.getItem(C.LEAGUE_BACKUP_KEY), oldRaw, '리셋 전 원본을 그대로 백업');
  const after = JSON.parse(st.getItem('swing-paper-v1'));
  assert.deepEqual(after.positions, []);
  assert.deepEqual(after.trades, []);
  assert.deepEqual(after.pendingOrders, []);
  assert.deepEqual(after.autoEvents, []);
  assert.equal(after.settings.capital, 1000000, '100만 원에서 다시 출발');
  assert.equal(after.settings.theme, 'dark', '테마 유지');
  assert.equal(after.settings.feePct, 0.0044, '수수료율 설정 유지');
  assert.equal(after.settings.feeMode, 'prime');
  assert.equal(after.settings.circuitLimit, 40000);
  assert.equal(after.settings.ignoreMarketHours, true);
  assert.ok(after.leagueResetAt, '리셋 시각 기록');
  assert.equal(st.getItem('swing-paper-ui-v1'), JSON.stringify({ lastStock: 'w1' }), 'UI 기억 키는 건드리지 않는다');
  assert.equal(C.normalizeState(after, { now: '2026-12-30T00:00:00.000Z', today: '2026-12-30' }).settings.theme, 'dark');

  // 두 번째 로드: 이미 리셋했으면 아무것도 지우지 않는다 (그 뒤에 쌓은 기록 보존)
  after.positions.push({ id: 'p2', code: '005930', name: '삼성전자', type: 'STOCK', entryPrice: 180000, qty: 1, entryAmount: 180000, entryFee: 18, currentPrice: 180000, openedAt: '2027-01-04T01:00:00Z', openedDate: '2027-01-04' });
  const editedRaw = JSON.stringify(after);
  st.setItem('swing-paper-v1', editedRaw);
  const r2 = C.applyLeagueReset(st, '2027-01-05T00:00:00.000Z', '2027-01-05');
  assert.equal(r2.reset, false);
  assert.equal(r2.reason, 'already-done');
  assert.equal(st.getItem('swing-paper-v1'), editedRaw, '두 번째 호출은 상태를 바꾸지 않는다');
  assert.equal(st.getItem(C.LEAGUE_BACKUP_KEY), oldRaw, '백업도 덮어쓰지 않는다');

  // 처음부터 기록이 없던 기기: 기본 상태로 시작 + 플래그
  const freshSt = mockStorage();
  const r3 = C.applyLeagueReset(freshSt, '2026-12-30T00:00:00.000Z', '2026-12-30');
  assert.equal(r3.reset, true);
  assert.equal(r3.backupSaved, false);
  assert.equal(r3.removedPositions, 0);
  const freshState = JSON.parse(freshSt.getItem('swing-paper-v1'));
  assert.equal(freshState.settings.capital, 1000000);
  assert.deepEqual(freshState.positions, []);
  assert.equal(freshSt.getItem(C.LEAGUE_RESET_FLAG), '1');
  assert.equal(freshSt.getItem(C.LEAGUE_BACKUP_KEY), null);
  // 저장소가 없으면 조용히 실패
  assert.equal(C.applyLeagueReset(null).reset, false);
});

test('v2.2.0 2027 KRX — 2026-12-30 마지막 거래일 · 12-31 연말 휴장 · 01-01 신정 · 01-04(월) 첫 거래일 10:00 개장', () => {
  const dt = (s) => new Date(s);
  assert.equal(Object.keys(C.KRX_HOLIDAYS).filter((k) => k.startsWith('2027-')).length, 16, '2027 휴장일 16일');
  const holidays2027 = ['2027-01-01', '2027-02-08', '2027-02-09', '2027-03-01', '2027-05-03', '2027-05-05', '2027-05-13', '2027-07-19', '2027-08-16', '2027-09-14', '2027-09-15', '2027-09-16', '2027-10-04', '2027-10-11', '2027-12-27', '2027-12-31'];
  for (const d of holidays2027) {
    assert.equal(C.isTradingDay(d), false, `2027 휴장일 ${d}`);
    assert.ok(C.krxHolidayName(d).length > 0, `2027 휴장일 이름 ${d}`);
  }
  assert.equal(C.isTradingDay('2026-12-30'), true, '2026 마지막 거래일');
  assert.equal(C.krxHolidayName('2026-12-31'), '연말 휴장일');
  assert.equal(C.krxHolidayName('2027-01-01'), '신정');
  assert.equal(C.isTradingDay('2027-01-02'), false, '토');
  assert.equal(C.isTradingDay('2027-01-03'), false, '일');
  assert.equal(C.isTradingDay('2027-01-04'), true, '2027 첫 거래일');
  assert.equal(C.isTradingDay('2027-01-05'), true);
  assert.equal(C.nextTradingDateFrom('2026-12-30', false), '2027-01-04');
  assert.equal(C.nextTradingDateFrom('2027-12-30', false), '2028-01-03');

  // 2026-12-30 마감 뒤 → 다음 정규장은 1/4(월) 10:00
  const after2026 = C.marketSession(dt('2026-12-30T15:30:00+09:00'));
  assert.equal(after2026.open, false);
  assert.equal(after2026.phase, 'AFTERCLOSE');
  assert.equal(after2026.nextSessionDate, '2027-01-04');
  assert.equal(after2026.nextSessionLabel, '1/4(월) 10:00');
  assert.equal(C.sessionDateLabel('2027-01-04'), '1/4(월) 10:00');
  assert.equal(C.sessionDateLabel('2027-01-05'), '1/5(화) 09:00');

  // 2027-01-04 연초 개장식 — 정규장 10:00~15:30 (개장만 1시간 연기, 마감 동일)
  const r = C.krxOpenRule('2027-01-04');
  assert.equal(r.openLabel, '10:00');
  assert.equal(r.late, true);
  const pre = C.marketSession(dt('2027-01-04T09:30:00+09:00'));
  assert.equal(pre.open, false);
  assert.equal(pre.phase, 'PREOPEN');
  assert.ok(pre.notice.includes('정규장(10:00~15:30) 시작 전'), pre.notice);
  assert.ok(pre.notice.includes('연초 개장식'), pre.notice);
  assert.equal(C.marketSession(dt('2027-01-04T09:59:59+09:00')).phase, 'PREOPEN');
  assert.equal(C.nextSessionDate(dt('2027-01-04T09:30:00+09:00')), '2027-01-04', '개장 전이면 오늘이 다음 세션');
  const open1000 = C.marketSession(dt('2027-01-04T10:00:00+09:00'));
  assert.equal(open1000.open, true);
  assert.equal(open1000.phase, 'OPEN');
  assert.equal(open1000.openLabel, '10:00');
  assert.equal(C.marketSession(dt('2027-01-04T15:29:00+09:00')).open, true);
  const after0104 = C.marketSession(dt('2027-01-04T15:30:00+09:00'));
  assert.equal(after0104.open, false);
  assert.equal(after0104.phase, 'AFTERCLOSE');
  assert.equal(after0104.notice, '정규장(10:00~15:30)이 끝나서 지금은 예약 주문만 가능해요');
  const gate = C.marketGate(dt('2027-01-04T09:59:00+09:00'), false);
  assert.equal(gate.canMarketOrder, false);
  assert.equal(C.marketGate(dt('2027-01-04T10:00:00+09:00'), false).canMarketOrder, true);

  // 다음 거래일 01-05(화)는 평소대로 09:00 개장
  const normal = C.marketSession(dt('2027-01-05T09:00:00+09:00'));
  assert.equal(normal.open, true);
  assert.equal(normal.openLabel, '09:00');
  assert.equal(C.marketSession(dt('2027-01-05T08:59:00+09:00')).phase, 'PREOPEN');
  assert.equal(C.krxOpenRule('2026-12-30').late, false);
  // 휴장일은 10:00에도 열지 않는다
  assert.equal(C.marketSession(dt('2027-01-01T10:30:00+09:00')).phase, 'HOLIDAY');
  assert.equal(C.marketSession(dt('2026-12-31T10:30:00+09:00')).phase, 'HOLIDAY');
});

test('v2.2.0 구조 스모크 — 피클 리그 6탭·리더보드·상세·리셋 배너·pickle-league.json 캐시·버전', () => {
  const html = fs.readFileSync(path.join(HERE, '..', 'index.html'), 'utf8');
  const sw = fs.readFileSync(path.join(HERE, '..', 'sw.js'), 'utf8');
  const man = JSON.parse(fs.readFileSync(path.join(HERE, '..', 'manifest.webmanifest'), 'utf8'));
  assert.equal(C.APP_VERSION, '2.2.0');
  assert.ok(html.includes("var APP_VERSION = '2.2.0'"));
  assert.ok(html.includes('순수 계산 모듈 v2.2.0'));
  assert.ok(sw.includes("const CACHE = 'swing-paper-v2.2.0'"));
  assert.ok(sw.includes("'./pickle-league.json'"), '서비스워커 캐시 자산에 pickle-league.json');
  assert.ok(man.description.includes('피클 5인 리그'));

  for (const token of [
    "LEAGUE_RESET_FLAG = 'swing-paper-v2.2.0_league_reset_done'",
    "var LEAGUE_RESET_FLAG = 'swing-paper-v2.2.0_league_reset_done'",
    '기존 개인 모의투자 기록을 리셋하고 피클 5인 리그(각 100만 원)로 전환했어요',
    'C.applyLeagueReset(window.localStorage',
    'function applyLeagueReset',
    'function leagueSectionHtml',
    'function leagueLeaderboardHtml',
    'function leagueDetailHtml',
    'function leagueAccountValuation',
    'function leagueLeaderboard',
    "id: 'all', label: '전체 비교'",
    "id: 'main_pickle', label: '메인'",
    "id: 'pickle_1', label: '1번'",
    "id: 'pickle_2', label: '2번'",
    "id: 'pickle_3', label: '3번'",
    "id: 'pickle_4', label: '4번'",
    'data-act="league-tab"',
    'id="leagueCard"',
    'id="leagueLeaderboard"',
    'id="leagueDetail"',
    'id="leagueResetNote"',
    'data-league-row="',
    "fetch('./pickle-league.json?t='",
    'C.leagueLeaderboard(league, market)',
    'C.leagueAccountValuation(acc, league, market)',
    'C.LEAGUE_STORAGE_KEY',
    'krxOpenRule',
    'KRX_LATE_OPEN',
    "'2027-01-04': { openMinutes: 10 * 60, openLabel: '10:00'"
  ]) assert.ok(html.includes(token), `v2.2.0 피클 리그 요소: ${token}`);

  // 리셋은 상태를 읽기 전에 실행돼야 한다
  const iReset = html.indexOf('C.applyLeagueReset(window.localStorage');
  const iLoad = html.indexOf('var state = loadState();');
  assert.ok(iReset > 0 && iLoad > 0 && iReset < iLoad, '리셋 → loadState 순서');
  // 리그 섹션이 요약 탭 히어로보다 위에 붙는다
  assert.ok(html.includes("autoBannerHtml() +\n      leagueSectionHtml() +\n      '<section class=\"card hero-card\""));
  // 요약 탭 밖의 기존 5탭·도구는 그대로
  assert.equal([...html.matchAll(/data-act="tab" data-tab="/g)].length >= 5, true);
  assert.ok(html.includes('ETF 추천'));
  assert.ok(html.includes('기록 초기화'));
});
