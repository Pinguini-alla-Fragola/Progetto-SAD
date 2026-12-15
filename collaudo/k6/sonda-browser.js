// Tempo percepito in un browser vero (QS-03: elenco entro 2 s dal clic, conferma entro 3 s).
// Va eseguito in parallelo a main.js. Richiede Chrome o Chromium.
import http from 'k6/http';
import { browser } from 'k6/browser';
import { check, sleep, fail } from 'k6';
import { Trend } from 'k6/metrics';
import { BASE, GATE_EMAIL, GATE_PASSWORD, PASSWORD, ACCOUNT, SCRITTURE, MARCATORE, vietaDemo } from './lib/config.js';

vietaDemo('sonda-browser.js');

const elenco = new Trend('ui_elenco_in_programmazione', true);
const invio = new Trend('ui_conferma_invio', true);
const caricamento = new Trend('ui_apertura_area', true);
const GIRI = Number(__ENV.GIRI || 30);
const PAUSA = Number(__ENV.PAUSA || 20);

export const options = {
    scenarios: {
        ui: { executor: 'shared-iterations', vus: 1, iterations: 1, maxDuration: '40m', options: { browser: { type: 'chromium' } } },
    },
    thresholds: {
        ui_elenco_in_programmazione: ['p(95)<2000'],
        ...(SCRITTURE ? { ui_conferma_invio: ['p(95)<3000'] } : {}),
        checks: ['rate>0.99'],
    },
    summaryTrendStats: ['count', 'med', 'p(95)', 'max'],
};

async function utente(email, gate) {
    const context = await browser.newContext({ viewport: { width: 1280, height: 800 } });
    if (gate.length) await context.addCookies(gate);
    const page = await context.newPage();
    await page.goto(`${BASE}/login`, { waitUntil: 'load' });
    await page.locator('#email').fill(email);
    await page.locator('#password').fill(PASSWORD);
    await Promise.all([page.waitForNavigation(), page.locator('#btnLogin').click()]);
    if (page.url().includes('/login')) fail(`Accesso fallito per ${email}`);
    return { context, page };
}

function cookieGateway() {
    if (!GATE_EMAIL) return [];
    const res = http.post(`${BASE}/invito/login`, JSON.stringify({ email: GATE_EMAIL, password: GATE_PASSWORD }),
        { headers: { 'Content-Type': 'application/json', Origin: BASE } });
    if (res.status !== 204) fail(`Gateway: ${res.status}`);
    return Object.entries(res.cookies).map(([name, v]) => ({
        name, value: v[0].value, url: BASE, secure: true, httpOnly: true, sameSite: 'Lax',
    }));
}

export default async function () {
    const gate = cookieGateway();
    const banco = await utente(ACCOUNT.banco[0], gate);
    const opt = SCRITTURE ? await utente(ACCOUNT.opt[0], gate) : null;

    try {
        for (let i = 0; i < GIRI; i++) {
            let inizio = Date.now();
            await banco.page.goto(`${BASE}/banco/dashboard#richieste`, { waitUntil: 'load' });
            const filtro = banco.page.locator('#coda select[data-filter="stato"]');
            await filtro.waitFor({ state: 'visible' });
            caricamento.add(Date.now() - inizio);

            // Si riparte sempre da "tutti gli stati", poi si misura il clic sul filtro.
            await filtro.selectOption('');
            sleep(1);
            inizio = Date.now();
            await Promise.all([
                banco.page.waitForResponse(/banco\/richieste\/coda\?.*stato=in_programmazione/i),
                filtro.selectOption('IN_PROGRAMMAZIONE'),
            ]);
            await banco.page.waitForFunction(() => {
                const box = document.querySelector('#coda');
                const righe = box.querySelectorAll('.request-row');
                if (!righe.length) return /nessun|vuota/i.test(box.textContent);
                return Array.from(righe).every((r) => r.querySelector('.badge-in_programmazione'));
            });
            elenco.add(Date.now() - inizio);
            check(null, { 'elenco visibile': () => true });

            if (opt && i % 3 === 0) {
                await opt.page.goto(`${BASE}/richieste/nuova`, { waitUntil: 'load' });
                await opt.page.locator('#misuraId').selectOption({ index: 1 });
                await opt.page.locator('#comune-testo').type('Napoli');
                await opt.page.locator('#comune-elenco li >> nth=0').click();
                await opt.page.locator('#description').fill(`${MARCATORE}: invio dalla sonda browser.`);
                inizio = Date.now();
                await Promise.all([opt.page.waitForNavigation(), opt.page.locator('#btnInvia').click()]);
                invio.add(Date.now() - inizio);
                check(opt.page.url(), { 'invio confermato': (u) => !u.includes('/richieste/nuova') });
            }
            sleep(PAUSA);
        }
    } finally {
        await banco.context.close();
        if (opt) await opt.context.close();
    }
}
