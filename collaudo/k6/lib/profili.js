import { OPT_ORARI } from './dati.js';
import { PROFILO, SCALA, VU_CARICO, FLUSSI_SSE, DURATA, SCRITTURE, LIVELLI, PESANTI, ACCOUNT_ESTESI, TOTALE_ACCOUNT,
    BANCO_EXTRA, VU_COPERTURA, GIRI_COPERTURA, FIXTURE } from './config.js';

// La verifica della fixture #695 ha senso solo se le OPT dei casi di Napoli fanno parte delle sessioni
// (FIXTURE=1, ACCOUNT_ESTESI=1 o profilo tutti); si può forzare con FIXTURE_ORARI=0|1.
const flagFixture = String(__ENV.FIXTURE_ORARI ?? __ENV.VERIFICA_FIXTURE ?? (FIXTURE ? '1' : '0')).toLowerCase();
export const FIXTURE_ORARI_ATTIVA = !['0', 'false', 'no', 'esclusa', 'off'].includes(flagFixture);

const secondi = (d) => {
    const m = /^(\d+)(s|m|h)$/.exec(d);
    if (!m) throw new Error(`DURATA non valida: ${d} (esempi: 90s, 20m, 2h)`);
    return Number(m[1]) * { s: 1, m: 60, h: 3600 }[m[2]];
};

const sonda = (durata) => ({
    executor: 'constant-arrival-rate', exec: 'sonda', rate: 1, timeUnit: '10s', duration: durata, preAllocatedVUs: 1, maxVUs: 3,
});
const sse = (durata, vus = FLUSSI_SSE) => (vus > 0
    ? { sse: { executor: 'constant-vus', exec: 'flussoSse', vus, duration: durata, gracefulStop: '0s' } }
    : {});
const ciclo = (durata, rate = 2) => (SCRITTURE
    ? { ciclo: { executor: 'constant-arrival-rate', exec: 'cicloCompleto', rate, timeUnit: '1m', duration: durata, preAllocatedVUs: 2, maxVUs: 10 } }
    : {});

const pesanti = (durata, rate = 6) => (PESANTI
    ? { pesanti: { executor: 'constant-arrival-rate', exec: 'operazioniPesanti', rate, timeUnit: '1m', duration: durata, preAllocatedVUs: 2, maxVUs: 10 } }
    : {});

const rampa = (tappe, extra = {}) => ({
    executor: 'ramping-arrival-rate', exec: 'giornataEtichettata', startRate: 0, timeUnit: '1s',
    preAllocatedVUs: 100, maxVUs: 1500,
    stages: tappe.map((t) => ({ target: Math.ceil(t.target * SCALA), duration: `${t.secondi}s` })),
    ...extra,
});

const gradini = (livelli, salita, tenuta) => livelli.flatMap((l) => [
    { target: l, secondi: salita, etichetta: `salita_${l}` },
    { target: l, secondi: tenuta, etichetta: `${l}` },
]);

const comuni = {
    errori_servizio: ['rate<=0.01'],
    invii_duplicati: ['count==0'],
    invii_persi: ['count==0'],
    violazioni_isolamento: ['count==0'],
    tempo_apertura_coda: ['p(95)<2000'],
};
const scritture = {
    tempo_invio_richiesta: ['p(95)<3000'],
    tempo_invio_scheda: ['p(95)<3000'],
    tempo_invio_conteggi: ['p(95)<3000'],
};
const vincoliFixtureOrari = FIXTURE_ORARI_ATTIVA
    ? {
        orari_incoerenti: ['count==0'],
        controlli_fixture_orari: [`count>=${OPT_ORARI.length}`],
    }
    : {};

// Fa comparire nel riepilogo una riga per ogni gradino.
const perGradino = (tappe) => Object.fromEntries(tappe.filter((t) => !t.etichetta.startsWith('salita')).flatMap((t) => [
    [`tempo_percorso{gradino:${t.etichetta}}`, ['p(95)>=0']],
    [`errori_servizio{gradino:${t.etichetta}}`, ['rate>=0']],
    [`tempo_apertura_coda{gradino:${t.etichetta}}`, ['p(95)>=0']],
    [`tempo_consultazione{gradino:${t.etichetta}}`, ['p(95)>=0']],
    [`tempo_calendario{gradino:${t.etichetta}}`, ['p(95)>=0']],
    [`tempo_trattativa{gradino:${t.etichetta}}`, ['p(95)>=0']],
    [`http_reqs{gradino:${t.etichetta}}`, ['count>=0']],
]));

const interrompi = (soglia) => [{ threshold: soglia, abortOnFail: true, delayAbortEval: '1m' }];

export function profilo() {
    if (PROFILO === 'smoke') {
        return {
            fixtureOrariAttiva: FIXTURE_ORARI_ATTIVA,
            scenarios: { smoke: { executor: 'shared-iterations', exec: 'verifica', vus: 1, iterations: 1, maxDuration: '3m' } },
            thresholds: {
                ...comuni,
                ...vincoliFixtureOrari,
                errori_servizio: ['rate==0'],
                checks: ['rate==1'],
            },
        };
    }

    if (PROFILO === 'qs03') {
        if (!SCRITTURE) throw new Error('qs03 invia richieste e schede: serve SCRITTURE=1 su un ambiente di prova.');
        const fase = (nome, inizio, durata) => {
            const base = { executor: 'constant-arrival-rate', rate: 1, timeUnit: '15s', duration: durata, startTime: inizio,
                preAllocatedVUs: 2, maxVUs: 10, tags: { fase: nome } };
            return { [`${nome}_banco`]: { ...base, exec: 'picco' }, [`${nome}_altri`]: { ...base, exec: 'consultazione' } };
        };
        const conFase = (s) => Object.fromEntries(Object.entries(s).map(([k, v]) => [`${k}{fase:misura}`, v]));
        return {
            scenarios: { ...fase('riscaldamento', '0s', '2m'), ...fase('misura', '2m', '15m'), ...sse('17m'), sonda: sonda('17m') },
            thresholds: {
                ...conFase({ ...comuni, ...scritture }),
                'tempo_apertura_coda_con_invii{fase:misura}': ['p(95)<2000'],
                'invii_saltati{fase:misura}': ['count==0'],
                'dropped_iterations': ['count==0'],
                'sse_tenuto': ['rate>0.99'],
            },
        };
    }

    if (PROFILO === 'carico') {
        const tenuta = DURATA || '20m';
        const totale = `${300 + secondi(tenuta) + 120}s`;
        return {
            scenarios: {
                giornata: { executor: 'ramping-vus', exec: 'giornata', startVUs: 0, gracefulRampDown: '30s',
                    stages: [{ duration: '5m', target: Math.ceil(VU_CARICO * SCALA) }, { duration: tenuta, target: Math.ceil(VU_CARICO * SCALA) }, { duration: '2m', target: 0 }] },
                ...ciclo(totale), ...sse(totale), ...pesanti(totale), sonda: sonda(totale),
            },
            thresholds: { ...comuni, ...(SCRITTURE ? scritture : {}), sse_tenuto: ['rate>0.99'] },
        };
    }

    if (PROFILO === 'stress') {
        const tappe = gradini([1, 2, 4, 8, 16, 32], 60, 180);
        const totale = `${tappe.reduce((a, t) => a + t.secondi, 0)}s`;
        return {
            tappe,
            scenarios: { stress: rampa(tappe), ...ciclo(totale), ...sse(totale), ...pesanti(totale), sonda: sonda(totale) },
            thresholds: {
                ...comuni, ...perGradino(tappe),
                errori_servizio: interrompi('rate<0.10'),
                tempo_percorso: interrompi('p(95)<15000'),
                violazioni_isolamento: ['count==0'],
            },
        };
    }

    if (PROFILO === 'spike') {
        const tappe = [
            { target: 1, secondi: 30, etichetta: 'salita_base' }, { target: 1, secondi: 120, etichetta: 'base' },
            { target: 20, secondi: 30, etichetta: 'salita_picco' }, { target: 20, secondi: 180, etichetta: 'picco' },
            { target: 1, secondi: 30, etichetta: 'salita_recupero' }, { target: 1, secondi: 240, etichetta: 'recupero' },
        ];
        return {
            tappe,
            scenarios: { spike: rampa(tappe), ...sse('630s'), sonda: sonda('630s') },
            thresholds: {
                ...perGradino(tappe),
                invii_duplicati: ['count==0'], invii_persi: ['count==0'], violazioni_isolamento: ['count==0'],
                'errori_servizio{gradino:recupero}': ['rate<=0.01'],
                'tempo_apertura_coda{gradino:recupero}': ['p(95)<2000'],
            },
        };
    }

    if (PROFILO === 'breakpoint') {
        const tappe = [5, 10, 15, 20, 30, 40, 60, 80].map((l) => ({ target: l, secondi: 150, etichetta: `${l}` }));
        return {
            tappe,
            scenarios: { breakpoint: rampa(tappe, { maxVUs: 3000 }), sonda: sonda('20m') },
            thresholds: {
                ...perGradino(tappe),
                errori_servizio: interrompi('rate<0.05'),
                tempo_percorso: interrompi('p(95)<10000'),
            },
        };
    }

    if (PROFILO === 'soak') {
        const durata = DURATA || '2h';
        return {
            scenarios: {
                giornata: { executor: 'constant-vus', exec: 'giornata', vus: Math.ceil(20 * SCALA), duration: durata },
                ...ciclo(durata, 1), ...sse(durata), ...pesanti(durata, 2), sonda: sonda(durata),
            },
            thresholds: { ...comuni, ...(SCRITTURE ? scritture : {}), sse_tenuto: ['rate>0.99'] },
        };
    }

    // Utenti contemporanei: ogni VU è una persona che apre pagine e si ferma a leggere (PAUSA_MIN/MAX).
    if (PROFILO === 'utenti') {
        const tappe = gradini(LIVELLI.length ? LIVELLI : [100, 250, 500, 1000, 2000, 3500, 5000, 7500, 10000], 60, 180);
        const totale = `${tappe.reduce((a, t) => a + t.secondi, 0)}s`;
        return {
            tappe,
            scenarios: {
                utenti: { executor: 'ramping-vus', exec: 'giornataEtichettata', startVUs: 0, gracefulRampDown: '0s',
                    stages: tappe.map((t) => ({ target: Math.ceil(t.target * SCALA), duration: `${t.secondi}s` })) },
                ...ciclo(totale), ...sse(totale), ...pesanti(totale), sonda: sonda(totale),
            },
            thresholds: {
                ...perGradino(tappe),
                errori_servizio: interrompi('rate<0.10'),
                tempo_percorso: interrompi('p(95)<15000'),
                invii_duplicati: ['count==0'], invii_persi: ['count==0'], violazioni_isolamento: ['count==0'],
            },
        };
    }

    // Tutti gli utenti della demo: una passata completa su ogni account distinto (514), separando le
    // sessioni extra del Banco (4), poi la scalata in utenti contemporanei.
    if (PROFILO === 'tutti') {
        const attesiDistinti = TOTALE_ACCOUNT * GIRI_COPERTURA;
        const attesiBancoExtra = BANCO_EXTRA * GIRI_COPERTURA;
        const iterazioniCopertura = attesiDistinti + attesiBancoExtra;
        const maxCopertura = __ENV.COPERTURA_MAX || '14m';
        const inizioScalata = __ENV.AVVIO_SCALATA || '15m';
        const tappe = gradini(LIVELLI.length ? LIVELLI : [100, 250, 500, 1000, 2000, 3500, 5000, 7500, 10000], 60, 180);
        const durataScalata = tappe.reduce((a, t) => a + t.secondi, 0);
        const totale = `${secondi(inizioScalata) + durataScalata}s`;
        return {
            tappe,
            fixtureOrariAttiva: FIXTURE_ORARI_ATTIVA,
            scenarios: {
                copertura: { executor: 'shared-iterations', exec: 'copertura', vus: Math.min(VU_COPERTURA, iterazioniCopertura),
                    iterations: iterazioniCopertura, maxDuration: maxCopertura, tags: { fase: 'copertura' } },
                scalata: { executor: 'ramping-vus', exec: 'giornataEtichettata', startTime: inizioScalata, startVUs: 0, gracefulRampDown: '0s',
                    stages: tappe.map((t) => ({ target: Math.ceil(t.target * SCALA), duration: `${t.secondi}s` })) },
                ...ciclo(totale), ...sse(totale), ...pesanti(totale), sonda: sonda(totale),
            },
            thresholds: {
                ...perGradino(tappe),
                ...vincoliFixtureOrari,
                utenti_coperti: [`count>=${attesiDistinti}`],
                sessioni_banco_extra: [`count>=${attesiBancoExtra}`],
                account_mancanti: ['count==0'],
                consultazioni_fallite: ['count==0'],
                errori_servizio: interrompi('rate<0.10'),
                tempo_percorso: interrompi('p(95)<15000'),
                invii_duplicati: ['count==0'], invii_persi: ['count==0'], violazioni_isolamento: ['count==0'],
            },
        };
    }

    // Schede del browser aperte: ognuna tiene un flusso SSE. PICUS ne ammette 1000, 10 per account.
    if (PROFILO === 'connessioni') {
        const tappe = gradini(LIVELLI.length ? LIVELLI : ACCOUNT_ESTESI ? [100, 250, 500, 750, 1000, 1100] : [20, 50, 80, 100], 30, 120);
        const totale = `${tappe.reduce((a, t) => a + t.secondi, 0)}s`;
        return {
            tappe,
            scenarios: {
                sse: { executor: 'ramping-vus', exec: 'flussoSse', startVUs: 0, gracefulRampDown: '0s', gracefulStop: '0s',
                    stages: tappe.map((t) => ({ target: t.target, duration: `${t.secondi}s` })) },
                attivi: { executor: 'constant-vus', exec: 'giornataEtichettata', vus: 10, duration: totale },
                sonda: sonda(totale),
            },
            thresholds: { ...perGradino(tappe), sse_tenuto: ['rate>0.99'], errori_servizio: ['rate<=0.01'] },
        };
    }

    throw new Error(`PROFILO sconosciuto: ${PROFILO}`);
}
