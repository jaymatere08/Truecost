// Independent re-implementation of the APR maths, used only to produce the expected values in
// eval/cases/*.expected.json. It shares no code with the Java engine: cash flows are built directly
// and the IRR is found by plain bisection. Run: node eval/tools/independent-apr.mjs
import { writeFileSync, mkdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { cases } from './cases.mjs';

const GST = 0.18;
const r2 = (x) => Math.round(x * 100) / 100;

function chargeValue(c, principal) {
    const base = c.amount > 0 ? c.amount : (c.percentOfPrincipal / 100) * principal;
    return c.gstExtra ? base * (1 + GST) : base;
}

function emiFor(amount, annualPct, n, flat) {
    if (flat) return (amount + amount * (annualPct / 100) * (n / 12)) / n;
    const i = annualPct / 1200;
    if (i === 0) return amount / n;
    return (amount * i) / (1 - Math.pow(1 + i, -n));
}

function irrBisect(flows) {
    const npv = (r) => flows.reduce((s, f, t) => s + f / Math.pow(1 + r, t), 0);
    let lo = -0.5, hi = 1;
    for (let k = 0; k < 300; k++) {
        const mid = (lo + hi) / 2;
        // borrower's flows (money in first, money out later): NPV rises with the rate, so NPV > 0 means too high
        if (npv(mid) > 0) hi = mid; else lo = mid;
    }
    return (lo + hi) / 2;
}

function analyse(t) {
    const annual = t.ratePeriod === 'MONTHLY' ? t.statedRatePercent * 12 : t.statedRatePercent;
    if (t.productType === 'CREDIT_CARD' || t.tenureMonths === 0) {
        const fees = t.charges.filter((c) => c.timing === 'ANNUAL').reduce((s, c) => s + chargeValue(c, 0), 0)
            + t.charges.filter((c) => c.timing === 'MONTHLY').reduce((s, c) => s + 12 * chargeValue(c, 0), 0);
        return { trueAprPercent: r2(annual), effectiveAnnualPercent: r2((Math.pow(1 + annual / 1200, 12) - 1) * 100), extraCost: r2(fees) };
    }
    const n = t.tenureMonths;
    const P = t.principal;
    const flat = t.interestMethod === 'FLAT';
    const sum = (timing) => t.charges.filter((c) => c.timing === timing).reduce((s, c) => s + chargeValue(c, P), 0);
    const deducted = sum('UPFRONT_DEDUCTED');
    const paid = sum('UPFRONT_PAID');
    const financed = sum('UPFRONT_FINANCED');
    const monthly = sum('MONTHLY');
    const yearly = sum('ANNUAL');
    const emi = t.statedEmi > 0 ? t.statedEmi : emiFor(P + financed, annual, n, flat);

    const flows = [P - deducted - paid];
    for (let m = 1; m <= n; m++) flows.push(-(emi + monthly + ((m - 1) % 12 === 0 ? yearly : 0)));
    const i = irrBisect(flows);
    const totalPaid = paid - flows.slice(1).reduce((a, b) => a + b, 0);
    const advertised = emiFor(P, annual, n, false) * n - P;
    const actual = totalPaid - (P - deducted);
    return {
        emi: r2(emi),
        netDisbursed: r2(P - deducted),
        totalPaid: r2(totalPaid),
        trueAprPercent: r2(i * 12 * 100),
        effectiveAnnualPercent: r2((Math.pow(1 + i, 12) - 1) * 100),
        extraCost: r2(actual - advertised),
    };
}

const outDir = join(dirname(fileURLToPath(import.meta.url)), '..', 'cases');
mkdirSync(outDir, { recursive: true });
for (const c of cases) {
    const terms = structuredClone(c.terms);
    const expected = analyse(terms);
    if (c.statedAprIsCorrect) terms.statedAprPercent = expected.trueAprPercent; // the document states the right APR
    writeFileSync(join(outDir, `${c.id}.expected.json`),
        JSON.stringify({ id: c.id, terms, expected, expectedFindings: c.expectedFindings }, null, 2) + '\n');
    console.log(c.id.padEnd(42), 'APR', String(expected.trueAprPercent).padStart(6), ' extra', expected.extraCost, ' emi', expected.emi ?? '-');
}
