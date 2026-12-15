// Configurazione da variabili d'ambiente. Nessuna credenziale è scritta nel codice.
import { BASE_DEMO, OPT_SIMULAZIONE, OPERATORI_SIMULAZIONE, OPT_ORARI } from './dati.js';

// Ambiente di collaudo ISOLATO: mai la demo condivisa. Il controllo avviene all'avvio, prima di qualsiasi richiesta.
export const DEMO_CONDIVISA = 'demo.picus.strawberrypenguin.it';
// Nessun ripiego implicito (nemmeno localhost): l'indirizzo va indicato. Un indirizzo locale esplicito resta possibile.
export const BASE = String(__ENV.BASE_URL || '').trim().replace(/\/+$/, '');
if (!BASE) {
    throw new Error('BASE_URL manca o è vuoto: indica l\'ambiente di collaudo isolato (anche un indirizzo locale, ma esplicito). '
        + 'Nessuna richiesta è stata inviata.');
}
// Sulla demo condivisa è ammessa una sola eccezione, esplicita: DEMO_SOLO_SMOKE=1 con il profilo smoke (un VU, letture)
// tramite main.js, senza scritture, rettifiche né account estesi. Ogni altro profilo o ingresso resta vietato.
export const SULLA_DEMO = BASE.toLowerCase().includes(DEMO_CONDIVISA);
const INGRESSO_VIETATO_SU_DEMO = /(?:^|[\\/])(pulizia|sonda-browser)\.js(?::|\b)/i.test(String(new Error().stack || ''));
const VERIFICA_DEMO = !INGRESSO_VIETATO_SU_DEMO
    && __ENV.DEMO_SOLO_SMOKE === '1' && (__ENV.PROFILO || 'smoke') === 'smoke'
    && __ENV.SCRITTURE !== '1' && __ENV.ABILITA_RETTIFICHE !== '1' && __ENV.ACCOUNT_ESTESI !== '1';
if (SULLA_DEMO && !VERIFICA_DEMO) {
    throw new Error(`BASE_URL punta alla demo condivisa (${DEMO_CONDIVISA}): le prove di carico e gli script ausiliari `
        + 'vanno eseguiti solo su un ambiente di collaudo isolato concordato con PO e tester. Sulla demo è ammesso solo '
        + 'lo smoke di verifica tramite main.js (DEMO_SOLO_SMOKE=1, profilo smoke, senza SCRITTURE, ABILITA_RETTIFICHE e ACCOUNT_ESTESI). '
        + 'Nessuna richiesta è stata inviata.');
}

export function vietaDemo(ingresso = 'questo script') {
    if (SULLA_DEMO) {
        throw new Error(`BASE_URL punta alla demo condivisa (${DEMO_CONDIVISA}): ${ingresso} è vietato sulla demo condivisa `
            + '(anche con DEMO_SOLO_SMOKE=1 o profilo smoke). Usa un ambiente di collaudo isolato. Nessuna richiesta è stata inviata.');
    }
}

if (SULLA_DEMO) console.warn('[demo condivisa] smoke di verifica in sola lettura: un solo utente virtuale, nessuna scrittura.');
export const HTTPS = BASE.startsWith('https://');

export const PROFILO = __ENV.PROFILO || 'smoke';
export const SCRITTURE = __ENV.SCRITTURE === '1';
export const ABILITA_RETTIFICHE = __ENV.ABILITA_RETTIFICHE === '1';

// Gateway a inviti della demo online. Vuoto = installazione senza gateway.
export const GATE_EMAIL = __ENV.GATE_EMAIL || '';
export const GATE_PASSWORD = __ENV.GATE_PASSWORD || '';

export const PASSWORD = __ENV.PICUS_PASSWORD || '';

const lista = (nome, predefinita) => (__ENV[nome] ? __ENV[nome].split(',').map((v) => v.trim()).filter(Boolean) : predefinita);
// ACCOUNT_ESTESI=1: tutti i 514 account (serve prima strumenti/abilita-account-simulazione.sql sul server).
// Il profilo "tutti" usa per definizione tutti gli account della demo.
export const ACCOUNT_ESTESI = __ENV.ACCOUNT_ESTESI === '1' || PROFILO === 'tutti';
export const FIXTURE = __ENV.FIXTURE === '1' || ACCOUNT_ESTESI;
const simulati = (elenco) => (ACCOUNT_ESTESI ? elenco : FIXTURE ? elenco.slice(0, 3) : []);

export const ACCOUNT = {
    banco: lista('ACCOUNT_BANCO', [BASE_DEMO.banco]),
    // Con FIXTURE=1 ci sono anche le tre OPT dei casi sugli orari (password per tutte dalla PR #695).
    opt: lista('ACCOUNT_OPT', [...new Set([...BASE_DEMO.opt, ...simulati(OPT_SIMULAZIONE), ...(FIXTURE ? OPT_ORARI : [])])]),
    operatore: lista('ACCOUNT_OPERATORE', [BASE_DEMO.operatore, ...simulati(OPERATORI_SIMULAZIONE)]),
};

const num = (nome, predefinito) => (__ENV[nome] ? Number(__ENV[nome]) : predefinito);

// Il limitatore di PICUS ammette 60 accessi ogni 5 minuti per IP: tenere SESSIONI <= 55.
// Sessioni aggiuntive del Banco nel profilo "tutti": ha un solo account ma, di fatto, più persone al banco.
export const BANCO_EXTRA = num('BANCO_EXTRA', 4);
export const TOTALE_ACCOUNT = ACCOUNT.banco.length + ACCOUNT.opt.length + ACCOUNT.operatore.length;
export const SESSIONI = num('SESSIONI', { smoke: 0, qs03: 50, utenti: 55, connessioni: ACCOUNT_ESTESI ? 220 : 50, tutti: TOTALE_ACCOUNT + BANCO_EXTRA }[PROFILO] ?? 20);
export const SCALA = num('SCALA', 1);
export const VU_CARICO = num('VU_CARICO', 50);
export const FLUSSI_SSE = num('FLUSSI_SSE', { smoke: 0, qs03: 50, utenti: 50, tutti: 200 }[PROFILO] ?? 20);
export const DURATA = __ENV.DURATA || '';
export const QUOTA_RITENTATIVI = num('QUOTA_RITENTATIVI', 0.1);
// Quota delle giornate di OPT e operatori che consulta anche calendario, proposte e orari (PR #695).
export const QUOTA_ORARI = num('QUOTA_ORARI', 0.4);
// Profilo "tutti": passate complete su ogni account (VU in parallelo) e giri di copertura.
export const VU_COPERTURA = num('VU_COPERTURA', 50);
export const GIRI_COPERTURA = num('GIRI_COPERTURA', 1);
export const QUOTA_INVII = num('QUOTA_INVII', PROFILO === 'utenti' || PROFILO === 'tutti' ? 0.02 : 0.15);

export const MARCATORE = 'Collaudo di carico K6';

// Attesa fra un'azione e la successiva dello stesso utente (s). Nel profilo utenti ogni VU è una persona.
export const PAUSA_MIN = num('PAUSA_MIN', PROFILO === 'utenti' || PROFILO === 'tutti' ? 20 : 3);
export const PAUSA_MAX = num('PAUSA_MAX', PROFILO === 'utenti' || PROFILO === 'tutti' ? 40 : 8);
// Ripartizione del traffico fra i ruoli, in percentuale. Nel profilo utenti segue i dati (450 OPT, 60 operatori).
const [mixBanco, mixOpt] = lista('MIX', PROFILO === 'utenti' || PROFILO === 'connessioni' || PROFILO === 'tutti' ? [2, 86, 12] : [20, 55, 25]).map(Number);
export const MIX = { banco: mixBanco / 100, opt: mixOpt / 100 };
export const LIVELLI = lista('LIVELLI', []).map(Number);
export const RISORSE = __ENV.RISORSE !== '0'; // scarica CSS, JS e immagini alla prima visita
export const PESANTI = __ENV.PESANTI !== '0'; // esportazioni, ricerche e mappa del Banco

// Il login è limitato a 60 ogni 5 minuti per IP: oltre 55 sessioni la preparazione attende fra un blocco e l'altro.
export const SETUP_TIMEOUT = `${8 + 6 * Math.floor(Math.max(SESSIONI, 12) / 55)}m`;
