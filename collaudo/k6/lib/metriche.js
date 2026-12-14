import { Counter, Gauge, Rate, Trend } from 'k6/metrics';

// Tempi per operazione (ms). Sono tempi HTTP: il tempo percepito si misura con sonda-browser.js.
export const T = {
    apertura_coda: new Trend('tempo_apertura_coda', true),
    apertura_coda_con_invii: new Trend('tempo_apertura_coda_con_invii', true),
    invio_richiesta: new Trend('tempo_invio_richiesta', true),
    invio_scheda: new Trend('tempo_invio_scheda', true),
    invio_conteggi: new Trend('tempo_invio_conteggi', true),
    consultazione: new Trend('tempo_consultazione', true),
    comando_banco: new Trend('tempo_comando_banco', true),
    percorso: new Trend('tempo_percorso', true),
    login: new Trend('tempo_login', true),
    statiche: new Trend('tempo_risorse_statiche', true),
    esportazione: new Trend('tempo_esportazione', true),
    ricerca: new Trend('tempo_ricerca', true),
    calendario: new Trend('tempo_calendario', true),
    trattativa: new Trend('tempo_trattativa', true),
    offerta: new Trend('tempo_offerta', true),
    sonda_app: new Trend('sonda_solo_app', true),
    sonda_gate: new Trend('sonda_gateway_e_app', true),
};

export const errori = new Rate('errori_servizio');
export const troppeRichieste = new Counter('risposte_429');
export const errori5xx = new Counter('risposte_5xx');
export const confermate = new Counter('richieste_confermate');
export const duplicati = new Counter('invii_duplicati');
export const perse = new Counter('invii_persi');
export const saltati = new Counter('invii_saltati');
export const violazioni = new Counter('violazioni_isolamento');
export const utentiCoperti = new Counter('utenti_coperti');
export const accountMancanti = new Counter('account_mancanti');
export const sessioniBancoExtra = new Counter('sessioni_banco_extra');
export const consultazioniFallite = new Counter('consultazioni_fallite');
export const orariIncoerenti = new Counter('orari_incoerenti');
export const controlliFixtureOrari = new Counter('controlli_fixture_orari');
export const fixtureOrariNonVerificata = new Counter('fixture_orari_non_verificata');
export const rettificheDaVerificare = new Counter('rettifiche_da_verificare');
export const cicli = new Counter('cicli_completati');
export const cicliInterrotti = new Counter('cicli_interrotti');
export const sseTenuto = new Rate('sse_tenuto');
export const sseRifiutati = new Counter('sse_rifiutati_503');
export const archivioPrima = new Gauge('richieste_opt_prima');
export const archivioDopo = new Gauge('richieste_opt_dopo');
export const dati = {
    richieste: new Gauge('dati_richieste_totali'),
    opt: new Gauge('dati_account_opt'),
    operatori: new Gauge('dati_account_operatori'),
};

// Stato isolato per VU: evita che una consultazione fallita venga conteggiata come copertura valida.
let erroreFlussoCorrente = false;
export function azzeraErroreFlusso() {
    erroreFlussoCorrente = false;
}
export function segnalaErroreFlusso() {
    erroreFlussoCorrente = true;
}
export function haErroreFlusso() {
    return erroreFlussoCorrente;
}
