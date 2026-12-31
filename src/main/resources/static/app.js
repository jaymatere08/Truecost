const $ = (id) => document.getElementById(id);
const inr = (n) => '₹' + Number(n).toLocaleString('en-IN', { maximumFractionDigits: 0 });
const pct = (n) => Number(n).toFixed(2) + '%';
const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
let auditId = null;

function esc(s) {
    return String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}

/* ------------------------------------------------------------------ */
/* 3D gold dust: points in a slowly rotating volume, projected with depth */
/* ------------------------------------------------------------------ */
(function starfield() {
    const canvas = $('space');
    const ctx = canvas.getContext('2d');
    let w, h, dpr;
    const N = 110;
    const stars = Array.from({ length: N }, () => ({
        x: (Math.random() - 0.5) * 2, y: (Math.random() - 0.5) * 2, z: Math.random() * 2 - 1,
        hue: 192 + Math.random() * 12,
    }));
    let mx = 0, my = 0, angle = 0;
    function size() {
        dpr = Math.min(window.devicePixelRatio || 1, 2);
        w = canvas.width = innerWidth * dpr;
        h = canvas.height = innerHeight * dpr;
    }
    addEventListener('resize', size);
    addEventListener('mousemove', (e) => { mx = e.clientX / innerWidth - 0.5; my = e.clientY / innerHeight - 0.5; });
    size();
    function frame() {
        ctx.clearRect(0, 0, w, h);
        angle += reduceMotion ? 0 : 0.00035;
        const ca = Math.cos(angle + mx * 0.3), sa = Math.sin(angle + mx * 0.3);
        const cb = Math.cos(my * 0.25), sb = Math.sin(my * 0.25);
        const f = Math.min(w, h) * 0.9;
        for (const s of stars) {
            let x = s.x * ca - s.z * sa;
            let z = s.x * sa + s.z * ca;
            let y = s.y * cb - z * sb;
            z = s.y * sb + z * cb;
            const depth = z + 2.4;
            const px = w / 2 + (x * f) / depth;
            const py = h / 2 + (y * f) / depth;
            const r = Math.max(0.4, (2.6 - depth) * 1.1) * dpr;
            const a = Math.max(0.06, 0.55 - depth / 6.5);
            ctx.beginPath();
            ctx.fillStyle = `hsla(${s.hue}, 45%, 30%, ${a})`;
            ctx.arc(px, py, r, 0, Math.PI * 2);
            ctx.fill();
        }
        requestAnimationFrame(frame);
    }
    frame();
})();

/* ------------------------------------------------------------------ */
/* Hero scene follows the mouse; cards tilt under the pointer           */
/* ------------------------------------------------------------------ */
(function interactions() {
    if (reduceMotion) return;
    const stage = document.querySelector('.stage');
    addEventListener('mousemove', (e) => {
        const x = e.clientX / innerWidth - 0.5;
        const y = e.clientY / innerHeight - 0.5;
        stage.style.setProperty('--ry', `${-18 + x * 16}deg`);
        stage.style.setProperty('--rx', `${10 - y * 10}deg`);
    });
    document.addEventListener('mousemove', (e) => {
        const el = e.target.closest('.tilt, .tilt-soft');
        document.querySelectorAll('.tilt, .tilt-soft').forEach((t) => {
            if (t !== el) { t.style.setProperty('--tx', '0deg'); t.style.setProperty('--ty', '0deg'); }
        });
        if (!el) return;
        const r = el.getBoundingClientRect();
        const strength = el.classList.contains('tilt-soft') ? 1.5 : 5;
        el.style.setProperty('--ty', `${((e.clientX - r.left) / r.width - 0.5) * strength}deg`);
        el.style.setProperty('--tx', `${-((e.clientY - r.top) / r.height - 0.5) * strength}deg`);
    });
})();

/* ------------------------------------------------------------------ */
/* Upload                                                              */
/* ------------------------------------------------------------------ */
function status(text, isError = false) {
    const el = $('status');
    el.hidden = !text;
    el.textContent = text || '';
    el.classList.toggle('error', isError);
}

const drop = $('drop');
function showFile(f) {
    $('file-name').textContent = f ? f.name : 'Drop your loan document here';
    drop.classList.toggle('has-file', !!f);
}
$('file').addEventListener('change', () => showFile($('file').files[0]));
['dragover', 'dragenter'].forEach((e) => drop.addEventListener(e, (ev) => { ev.preventDefault(); drop.classList.add('over'); }));
['dragleave', 'drop'].forEach((e) => drop.addEventListener(e, () => drop.classList.remove('over')));
drop.addEventListener('drop', (ev) => {
    ev.preventDefault();
    if (ev.dataTransfer.files.length) {
        $('file').files = ev.dataTransfer.files;
        showFile(ev.dataTransfer.files[0]);
    }
});

let stepTimer = null;
function startLoading(fast) {
    $('report').hidden = true;
    $('loading').hidden = false;
    $('loading').scrollIntoView({ behavior: reduceMotion ? 'auto' : 'smooth', block: 'center' });
    const items = [...$('steps').children];
    items.forEach((li) => li.className = '');
    let i = 0;
    items[0].className = 'active';
    // the pipeline is one request; the steps advance on a timer and the last one waits for the response
    stepTimer = setInterval(() => {
        if (i >= items.length - 1) return;
        items[i].className = 'done';
        items[++i].className = 'active';
    }, fast ? 350 : 2600);
}
async function stopLoading() {
    clearInterval(stepTimer);
    [...$('steps').children].forEach((li) => li.className = 'done');
    await new Promise((r) => setTimeout(r, reduceMotion ? 0 : 450));
    $('loading').hidden = true;
}

async function runAudit(request, fast = false) {
    $('audit-btn').disabled = true;
    $('demo-btn').disabled = true;
    status('');
    startLoading(fast);
    try {
        const res = await fetch(request.url, request.init);
        const data = await res.json().catch(() => ({}));
        if (!res.ok) throw new Error(data.detail || res.statusText || 'request failed');
        await stopLoading();
        render(data);
    } catch (e) {
        clearInterval(stepTimer);
        $('loading').hidden = true;
        status('Could not audit this document: ' + e.message, true);
        $('audit').scrollIntoView({ behavior: 'smooth' });
    } finally {
        $('audit-btn').disabled = false;
        $('demo-btn').disabled = false;
    }
}

$('upload-form').addEventListener('submit', (ev) => {
    ev.preventDefault();
    const file = $('file').files[0];
    if (!file) return;
    const body = new FormData();
    body.append('file', file);
    runAudit({ url: '/api/audits', init: { method: 'POST', body } });
});

// Demo: a digital personal loan with a financed insurance plan left out of the APR (eval case 01).
// Uses the terms endpoint, so it needs no document upload and no AI call.
const DEMO_TERMS = {
    lenderName: 'Vistara Credit Pvt Ltd (via QuickRupee app)', productType: 'PERSONAL_LOAN', digitalLending: true,
    principal: 200000, statedRatePercent: 15, ratePeriod: 'ANNUAL', interestMethod: 'REDUCING_BALANCE', rateType: 'FIXED',
    tenureMonths: 24, statedEmi: 0, statedAprPresent: true, statedAprPercent: 18.1, kfsPresent: true,
    coolingOffPresent: false, coolingOffDays: 0, foreclosureChargePercent: 5, foreclosureGstExtra: true,
    foreclosureLockInMonths: 6, penaltyClause: 'penal interest at the rate of 3% per month shall be added to the applicable rate of interest on the overdue amount and compounded monthly',
    penalInterestCapitalised: true, zeroCostEmiClaim: false,
    charges: [
        { name: 'Processing fee', category: 'PROCESSING_FEE', amount: 0, percentOfPrincipal: 3, timing: 'UPFRONT_DEDUCTED', gstExtra: true, disclosedInKfs: true, sourceQuote: '' },
        { name: 'Loan Protection Plan', category: 'INSURANCE', amount: 9500, percentOfPrincipal: 0, timing: 'UPFRONT_FINANCED', gstExtra: false, disclosedInKfs: false, sourceQuote: '' },
        { name: 'Cheque/NACH bounce charge', category: 'LATE_PAYMENT', amount: 750, percentOfPrincipal: 0, timing: 'CONTINGENT', gstExtra: false, disclosedInKfs: true, sourceQuote: '' },
    ],
};
$('demo-btn').addEventListener('click', () => runAudit({
    url: '/api/audits/terms?name=' + encodeURIComponent('Demo: QuickRupee instant personal loan'),
    init: { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(DEMO_TERMS) },
}, true));

/* ------------------------------------------------------------------ */
/* Report                                                              */
/* ------------------------------------------------------------------ */
function countUp(el, to, fmt, ms = 1400) {
    if (reduceMotion) { el.textContent = fmt(to); return; }
    const start = performance.now();
    const tick = (now) => {
        const p = Math.min(1, (now - start) / ms);
        const eased = 1 - Math.pow(1 - p, 4);
        el.textContent = fmt(to * eased);
        if (p < 1) requestAnimationFrame(tick);
    };
    requestAnimationFrame(tick);
}

function revealAll(root) {
    const els = root.querySelectorAll('.verdict, .kpi, .composition, .panel, .chat');
    els.forEach((el, i) => {
        el.classList.add('reveal');
        el.classList.remove('in');
        el.style.transitionDelay = `${Math.min(i, 8) * 70}ms`;
    });
    requestAnimationFrame(() => requestAnimationFrame(() => els.forEach((el) => el.classList.add('in'))));
}

function render(r) {
    auditId = r.id;
    const b = r.breakdown;
    const t = r.terms;
    const report = $('report');
    report.hidden = false;

    $('lender-line').textContent = [t.lenderName, r.fileName].filter(Boolean).join(' · ');
    $('headline').textContent = r.headline;
    $('explanation').textContent = r.explanation || '';

    // KPIs
    countUp($('k-rate'), b.advertisedAnnualRatePercent, pct);
    countUp($('k-apr'), b.trueAprPercent, pct);
    if (b.revolving) {
        $('k-total-label').textContent = 'Compounded yearly rate';
        countUp($('k-total'), b.effectiveAnnualPercent, pct);
        $('k-extra-label').textContent = 'Regular fees a year';
    } else {
        $('k-total-label').textContent = 'Total you repay';
        countUp($('k-total'), b.totalPaid, inr);
        $('k-extra-label').textContent = 'Extra over advertised';
    }
    countUp($('k-extra'), b.extraCost, inr);

    // 3D bars: heights relative to the larger of the two rates
    const bars = $('bars3d');
    const maxRate = Math.max(b.advertisedAnnualRatePercent, b.trueAprPercent, 1);
    const H = 190;
    bars.querySelector('.adv .cube').style.setProperty('--h', `${Math.max(8, (b.advertisedAnnualRatePercent / maxRate) * H)}px`);
    bars.querySelector('.tru .cube').style.setProperty('--h', `${Math.max(8, (b.trueAprPercent / maxRate) * H)}px`);
    $('bar-adv').textContent = pct(b.advertisedAnnualRatePercent);
    $('bar-apr').textContent = pct(b.trueAprPercent);
    bars.querySelectorAll('.val').forEach((v) => v.style.bottom = '');
    bars.classList.remove('grow');
    setTimeout(() => bars.classList.add('grow'), 300);
    bars.querySelector('.adv .val').style.cssText = `top:auto;bottom:${(b.advertisedAnnualRatePercent / maxRate) * H + 30}px`;
    bars.querySelector('.tru .val').style.cssText = `top:auto;bottom:${(b.trueAprPercent / maxRate) * H + 30}px`;

    // Composition of everything repaid
    const comp = $('composition');
    if (b.revolving) {
        comp.hidden = true;
    } else {
        comp.hidden = false;
        const parts = [
            { label: 'Money you actually receive', v: b.netDisbursed, c: '#245F73' },
            { label: 'Interest at the advertised rate', v: b.advertisedCostOfCredit, c: '#BBBDBC' },
            { label: 'Hidden extra cost', v: Math.max(0, b.extraCost), c: '#733E24' },
        ];
        const total = parts.reduce((s, p) => s + p.v, 0) || 1;
        $('comp-total').textContent = `${inr(b.totalPaid)} repaid in total`;
        $('comp-bar').innerHTML = parts.map((p) => `<div style="background:${p.c}" data-w="${(p.v / total) * 100}" title="${esc(p.label)}: ${inr(p.v)}"></div>`).join('');
        $('comp-legend').innerHTML = parts.map((p) => `<span><i style="background:${p.c}"></i>${esc(p.label)}<b>${inr(p.v)}</b></span>`).join('');
        setTimeout(() => $('comp-bar').querySelectorAll('div').forEach((d) => d.style.width = d.dataset.w + '%'), 400);
    }

    // Items
    const maxItem = Math.max(1, ...b.extraCostItems.map((i) => Math.abs(i.amount)));
    $('items').innerHTML = b.extraCostItems.length
        ? b.extraCostItems.map((i) => `<li><span>${esc(i.name)}</span><span class="amt">${inr(i.amount)}</span>
              <small>${esc(i.explanation)}</small><span class="meter"><span data-w="${(Math.abs(i.amount) / maxItem) * 100}"></span></span></li>`).join('')
            + `<li class="total"><span>Total extra</span><span class="amt">${inr(b.extraCost)}</span></li>`
        : '<li class="none">No charges beyond the advertised interest.</li>';
    setTimeout(() => $('items').querySelectorAll('.meter span').forEach((m) => m.style.width = m.dataset.w + '%'), 300);
    $('notes').innerHTML = b.notes.map((n) => `<li>${esc(n)}</li>`).join('');

    // Findings
    const violations = r.findings.filter((f) => f.severity === 'VIOLATION').length;
    const count = $('finding-count');
    count.textContent = r.findings.length ? `${violations} violation${violations === 1 ? '' : 's'} · ${r.findings.length} total` : 'all clear';
    count.classList.toggle('ok', violations === 0);
    $('findings').innerHTML = r.findings.length
        ? r.findings.map((f) => `
            <li class="${f.severity} stagger">
                <span class="sev">${f.severity}</span>
                <b>${esc(f.title)}</b>
                <p>${esc(f.detail)}</p>
                ${f.citation ? `<details><summary>RBI rule ${esc(f.citation.id)}: ${esc(f.citation.title)}</summary>
                    <p>${esc(f.citation.text)}</p><p class="cite">Source: ${esc(f.citation.source)}</p></details>` : ''}
            </li>`).join('')
        : '<li class="none">No RBI issues found in the terms that were extracted.</li>';
    $('findings').querySelectorAll('.stagger').forEach((li, i) => setTimeout(() => li.classList.add('in'), 500 + i * 140));

    // Terms
    const rows = [
        ['Lender', t.lenderName], ['Product', t.productType?.replaceAll('_', ' ').toLowerCase()],
        ['Principal', t.principal ? inr(t.principal) : '—'],
        ['Stated rate', `${t.statedRatePercent}% ${t.ratePeriod === 'MONTHLY' ? 'per month' : 'p.a.'} (${t.interestMethod === 'FLAT' ? 'flat' : 'reducing'}, ${t.rateType?.toLowerCase()})`],
        ['Tenure', t.tenureMonths ? t.tenureMonths + ' months' : '—'],
        ['EMI', b.emi ? inr(b.emi) : '—'],
        ['Stated APR', t.statedAprPresent ? pct(t.statedAprPercent) : 'not stated'],
        ['KFS', t.kfsPresent ? 'present' : 'missing'],
        ['Digital loan', t.digitalLending ? 'yes' : 'no'],
        ['Cooling-off', t.coolingOffPresent ? t.coolingOffDays + ' days' : 'none'],
        ['Foreclosure charge', t.foreclosureChargePercent ? `${t.foreclosureChargePercent}%${t.foreclosureGstExtra ? ' + GST' : ''}${t.foreclosureLockInMonths ? `, lock-in ${t.foreclosureLockInMonths} months` : ''}` : 'none'],
        ['Personal details masked', Object.values(r.maskedIdentifiers || {}).reduce((a, n) => a + n, 0)],
    ];
    $('terms').innerHTML = rows.map(([k, v]) => `<div><dt>${esc(k)}</dt><dd>${esc(v)}</dd></div>`).join('');
    $('disclaimer').textContent = r.disclaimer;
    $('warnings').textContent = (r.warnings || []).join(' ');
    $('messages').innerHTML = '';

    revealAll(report);
    report.scrollIntoView({ behavior: reduceMotion ? 'auto' : 'smooth' });
}

/* ------------------------------------------------------------------ */
/* Streaming chat                                                      */
/* ------------------------------------------------------------------ */
const TOOL_LABELS = {
    get_audit_summary: 'Reading the audit',
    foreclosure_cost: 'Calculating the foreclosure cost',
    what_if: 'Recalculating the scenario',
    repayment_schedule: 'Building the repayment schedule',
    search_rbi_rules: 'Searching RBI rules',
};

function addMessage(cls, text = '') {
    const el = document.createElement('div');
    el.className = 'msg ' + cls;
    el.textContent = text;
    $('messages').appendChild(el);
    $('messages').scrollTop = $('messages').scrollHeight;
    return el;
}

async function ask(question) {
    if (!auditId || !question.trim()) return;
    addMessage('user', question);
    const bot = addMessage('bot');
    const toolLine = document.createElement('span');
    toolLine.className = 'tool';
    const body = document.createElement('span');
    const typing = document.createElement('span');
    typing.className = 'typing';
    typing.innerHTML = '<i></i><i></i><i></i>';
    bot.append(toolLine, typing, body);
    const orb = document.querySelector('.bot-orb');
    orb.classList.add('thinking');
    const input = $('chat-input');
    input.disabled = true;
    try {
        const res = await fetch(`/api/audits/${auditId}/chat`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json', Accept: 'text/event-stream' },
            body: JSON.stringify({ message: question }),
        });
        if (!res.ok || !res.body) throw new Error((await res.text()) || res.statusText);
        const reader = res.body.getReader();
        const decoder = new TextDecoder();
        let buffer = '';
        for (;;) {
            const { value, done } = await reader.read();
            if (done) break;
            buffer += decoder.decode(value, { stream: true });
            let idx;
            while ((idx = buffer.indexOf('\n\n')) >= 0) {
                const raw = buffer.slice(0, idx);
                buffer = buffer.slice(idx + 2);
                let event = 'message';
                let data = '';
                for (const line of raw.split('\n')) {
                    if (line.startsWith('event:')) event = line.slice(6).trim();
                    else if (line.startsWith('data:')) data += line.slice(5);
                }
                const payload = data ? JSON.parse(data) : {};
                if (event === 'delta') {
                    typing.remove();
                    toolLine.classList.add('finished');
                    body.textContent += payload.text;
                } else if (event === 'tool') {
                    toolLine.classList.remove('finished');
                    toolLine.textContent = (TOOL_LABELS[payload.name] || payload.name) + '…';
                } else if (event === 'error') {
                    body.textContent += '\n' + payload.message;
                }
                $('messages').scrollTop = $('messages').scrollHeight;
            }
        }
        typing.remove();
        toolLine.classList.add('finished');
        if (!body.textContent) body.textContent = '(no answer)';
    } catch (e) {
        typing.remove();
        body.textContent = 'Could not get an answer: ' + e.message;
    } finally {
        orb.classList.remove('thinking');
        input.disabled = false;
        input.focus();
    }
}

$('chat-form').addEventListener('submit', (ev) => {
    ev.preventDefault();
    const q = $('chat-input').value;
    $('chat-input').value = '';
    ask(q);
});
document.querySelectorAll('.suggestions button').forEach((btn) => btn.addEventListener('click', () => ask(btn.dataset.q)));
