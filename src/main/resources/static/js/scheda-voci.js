/**
 * Voci della scheda trimestrale sul modello del committente, con le parole e i formati usati in tutte le viste:
 * modulo di operatori e OPT, totali e pannello della scheda del Banco. Nessun accesso alla pagina.
 */

export const CONTRATTI = Object.freeze({
    FULL_TIME_INDETERMINATO: 'Dipendente full time, indeterminato',
    PART_TIME_INDETERMINATO: 'Dipendente part-time, indeterminato',
    FULL_TIME_DETERMINATO: 'Dipendente full time, determinato',
    PART_TIME_DETERMINATO: 'Dipendente part-time, determinato',
    CO_CO_CO: 'Co.Co.Co.',
    PRESTAZIONE_OPERA: 'Prestazione d’opera',
    PRESTAZIONE_OCCASIONALE: 'Prestazione occasionale'
});

export const LIVELLI = Object.freeze(['C3', 'D1', 'D2', 'D3', 'E1', 'E2']);

/**
 * Gruppi dell'attività nell'ordine del modello. Ogni voce ha il campo del JSON (attivita.gruppo.campo) e il nome della
 * colonna dei totali del server.
 */
export const GRUPPI = Object.freeze([
    { gruppo: 'nuclei', titolo: 'Nuclei familiari', voci: [
        { campo: 'incontrati', etichetta: 'Incontrati', voce: 'NUCLEI_INCONTRATI' },
        { campo: 'serviziPubblici', etichetta: 'Accompagnati ai servizi pubblici', voce: 'NUCLEI_SERVIZI_PUBBLICI' },
        { campo: 'serviziPrivati', etichetta: 'Accompagnati ai servizi privati', voce: 'NUCLEI_SERVIZI_PRIVATI' }] },
    { gruppo: 'destinatari', titolo: 'Destinatari finali', voci: [
        { campo: 'donne', etichetta: 'Donne', voce: 'DONNE' },
        { campo: 'uomini', etichetta: 'Uomini', voce: 'UOMINI' }] },
    { gruppo: 'eta', titolo: 'Età', voci: [
        { campo: 'minori', etichetta: 'Meno di 18 anni', voce: 'ETA_MINORI' },
        { campo: 'da18a29', etichetta: 'Da 18 a 29 anni', voce: 'ETA_18_29' },
        { campo: 'da30a64', etichetta: 'Da 30 a 64 anni', voce: 'ETA_30_64' },
        { campo: 'da65', etichetta: '65 anni e più', voce: 'ETA_DA_65' }] },
    { gruppo: 'diCui', titolo: 'Di cui', voci: [
        { campo: 'disabilita', etichetta: 'Persone con disabilità', voce: 'DISABILITA' },
        { campo: 'paesiTerzi', etichetta: 'Cittadini di paesi terzi', voce: 'PAESI_TERZI' },
        { campo: 'stranieriMinoranze', etichetta: 'Stranieri e minoranze', voce: 'STRANIERI_MINORANZE' },
        { campo: 'senzaDimora', etichetta: 'Senza dimora', voce: 'SENZA_DIMORA' }] }
]);

/** Nome del controllo di una voce dell'attività nel modulo, senza punti: i selettori CSS non li ammettono. */
export const nomeVoce = (gruppo, campo) => `${gruppo}-${campo}`;

const MESI_BREVI = ['gennaio–marzo', 'aprile–giugno', 'luglio–settembre', 'ottobre–dicembre'];
const MESI = ['Gennaio, febbraio e marzo', 'Aprile, maggio e giugno', 'Luglio, agosto e settembre',
    'Ottobre, novembre e dicembre'];

// Il punto delle migliaia anche sotto 10.000, come nel modello Excel e come lo accettano i campi.
const NUMERO = new Intl.NumberFormat('it-IT', { maximumFractionDigits: 2, useGrouping: 'always' });
const EURO = new Intl.NumberFormat('it-IT', { minimumFractionDigits: 2, maximumFractionDigits: 2, useGrouping: 'always' });
const DATA = new Intl.DateTimeFormat('it-IT', { day: 'numeric', month: 'long', year: 'numeric', timeZone: 'UTC' });
const GIORNO = new Intl.DateTimeFormat('it-IT', { day: 'numeric', month: 'long', year: 'numeric', timeZone: 'Europe/Rome' });

/** @param {{anno: number, numero: number}} trimestre */
export const nomeTrimestre = ({ anno, numero }) => `${numero}º trimestre ${anno}`;
export const mesiTrimestre = ({ numero }) => MESI[numero - 1] ?? '';
export const opzioneTrimestre = trimestre => `${nomeTrimestre(trimestre)} · ${MESI_BREVI[trimestre.numero - 1]}`;
export const chiaveTrimestre = ({ anno, numero }) => `${anno}-${numero}`;

/** @returns {{anno: number, numero: number}|null} il trimestre di una chiave «2026-3», se valida */
export function leggiChiaveTrimestre(chiave) {
    const trovata = /^(\d{4})-([1-4])$/.exec(chiave ?? '');
    return trovata ? { anno: Number(trovata[1]), numero: Number(trovata[2]) } : null;
}

/**
 * Periodi che chi compila può aprire: l'ultimo trimestre concluso, il solo che si invia per la prima volta, e quelli già
 * inviati, che si riaprono per leggerli o rettificarli. Mentre il Banco tiene aperte le rettifiche si aprono anche i
 * trimestri precedenti rimasti senza scheda, per recuperarli. Tutto arriva dal server con il modulo.
 *
 * @param {{anno: number, numero: number}} ultimo ultimo trimestre concluso
 * @param {Array<{anno: number, numero: number}>} inviati trimestri già inviati
 * @param {{anno: number, numero: number}|null} primo con le rettifiche aperte, il primo trimestre recuperabile
 */
export function periodiApribili(ultimo, inviati = [], primo = null) {
    const chiavi = new Set([chiaveTrimestre(ultimo), ...inviati.map(chiaveTrimestre)]);
    const ordine = ({ anno, numero }) => anno * 4 + numero;
    const recuperabile = trimestre => primo !== null && ordine(trimestre) >= ordine(primo) && ordine(trimestre) <= ordine(ultimo);
    const apribile = trimestre => chiavi.has(chiaveTrimestre(trimestre)) || recuperabile(trimestre);
    const anniInviati = inviati.map(({ anno }) => anno);
    const anniRecupero = primo ? Array.from({ length: ultimo.anno - primo.anno + 1 }, (_, i) => ultimo.anno - i) : [];
    const anni = [...new Set([ultimo.anno, ...anniInviati, ...anniRecupero])].sort((a, b) => b - a);
    /** Il trimestre mostrato scegliendo un anno: lo stesso numero se si apre, altrimenti il più recente dell'anno. */
    const nellAnno = (anno, numero) => {
        if (apribile({ anno, numero })) return { anno, numero };
        const numeri = [4, 3, 2, 1].filter(n => apribile({ anno, numero: n }));
        return numeri.length ? { anno, numero: numeri[0] } : { anno: ultimo.anno, numero: ultimo.numero };
    };
    return { anni, apribile, inviato: trimestre => inviati.some(t => chiaveTrimestre(t) === chiaveTrimestre(trimestre)), nellAnno };
}

export const formattaNumero = valore => valore == null ? '—' : NUMERO.format(Number(valore));
/** Un importo con due decimali, senza simbolo: per i riepiloghi che scrivono «€» a parte. */
export const formattaImporto = valore => EURO.format(Number(valore ?? 0));
export const formattaEuro = valore => valore == null ? '—' : `${formattaImporto(valore)} €`;
/** Una data del calendario («1985-08-01») in parole, senza fuso: è un giorno, non un istante. */
export const formattaData = valore => valore ? DATA.format(new Date(valore + 'T00:00:00Z')) : '—';
/** Il giorno di un istante, ora di Roma. */
export const formattaGiorno = istante => istante ? GIORNO.format(new Date(istante)) : '';

const INTERO = /^(?:\d{1,3}(?:\.\d{3})+|\d+)$/;
const DECIMALE_VIRGOLA = /^(?:\d{1,3}(?:\.\d{3})+|\d+),\d+$/;
const DECIMALE_PUNTO = /^\d+\.\d+$/;
const MIGLIAIA = /^\d{1,3}(?:\.\d{3})+$/;

/**
 * Un numero intero scritto all'italiana («1.056» vale mille e cinquantasei).
 *
 * @returns {number|null} il numero, {@code null} se il campo è vuoto, {@code NaN} se non è un intero
 */
export function leggiIntero(testo) {
    const pulito = String(testo ?? '').replace(/\s+/g, '');
    if (!pulito) return null;
    return INTERO.test(pulito) ? Number(pulito.replaceAll('.', '')) : Number.NaN;
}

/**
 * Un numero con decimali scritto con la virgola («126,5») o con il punto («126.5»); «1.056» resta mille e
 * cinquantasei, come nella scrittura italiana. Limiti e numero di decimali li controlla il server.
 *
 * @returns {number|null} il numero, {@code null} se il campo è vuoto, {@code NaN} se non è un numero
 */
export function leggiDecimale(testo) {
    const pulito = String(testo ?? '').replace(/\s+/g, '');
    if (!pulito) return null;
    if (DECIMALE_VIRGOLA.test(pulito)) return Number(pulito.replaceAll('.', '').replace(',', '.'));
    if (MIGLIAIA.test(pulito)) return Number(pulito.replaceAll('.', ''));
    if (DECIMALE_PUNTO.test(pulito) || /^\d+$/.test(pulito)) return Number(pulito);
    return Number.NaN;
}

/** Un numero dal server scritto nel campo, con la virgola. */
export const scriviDecimale = valore => valore == null ? '' : String(valore).replace('.', ',');

const somma = valori => valori.reduce((totale, valore) => totale + valore, 0);
const noti = valori => valori.every(Number.isInteger);

/**
 * Le quadrature del modello sui numeri letti finora, per gli avvisi accanto ai campi. Decide il server, in
 * {@code RegoleScheda}: se la regola cambia lì, cambia anche qui.
 *
 * @param {Record<string, Record<string, number|null>>} attivita numeri per gruppo e campo
 * @returns {{destinatari: number|null, eta: number|null}} totale dei destinatari e somma delle fasce, se noti
 */
export function quadrature(attivita) {
    const destinatari = Object.values(attivita.destinatari ?? {});
    const eta = Object.values(attivita.eta ?? {});
    return {
        destinatari: destinatari.length && noti(destinatari) ? somma(destinatari) : null,
        eta: eta.length && noti(eta) ? somma(eta) : null
    };
}

/** Testo e tono della verifica delle fasce d'età; {@code null} finché i numeri non ci sono tutti. */
export function verificaEta({ destinatari, eta }) {
    if (destinatari == null || eta == null) return null;
    const totale = formattaNumero(destinatari);
    return eta === destinatari
        ? { valida: true, testo: `Le fasce d’età fanno ${totale}, come donne più uomini.` }
        : { valida: false,
            testo: `Le fasce d’età fanno ${formattaNumero(eta)}: devono fare ${totale}, come donne più uomini.` };
}

const VOCE_FIGURA = /^figure\[(\d+)\](?:\.(figura|ore))?$/;

/**
 * Il campo del modulo per un campo segnalato dal server. Le voci dell'attività hanno nomi senza punti; una voce delle
 * figure professionali ha i controlli figura-N e ore-N, e un errore sull'intero elenco va sul suo gruppo; il resto va
 * accanto al pulsante di invio.
 */
export function campoDelModulo(percorso) {
    const parti = percorso.split('.');
    if (parti[0] === 'attivita' && parti.length === 3) return nomeVoce(parti[1], parti[2]);
    if (parti[0] === 'inquadramento' && parti.length === 2) return parti[1];
    if (percorso === 'figure') return 'figure';
    const voce = VOCE_FIGURA.exec(percorso);
    if (voce) return `${voce[2] ?? 'figura'}-${voce[1]}`;
    return 'invio';
}

const dato = (etichetta, valore) => [etichetta, valore == null || valore === '' ? '—' : String(valore)];

/**
 * La scheda inviata in gruppi di voci da leggere, come nel modello: dati personali, inquadramento e figure
 * professionali con le ore per gli operatori, poi l'attività.
 *
 * @returns {{titolo: string, voci: [string, string][]}[]}
 */
export function descriviScheda(scheda) {
    const gruppi = [];
    const { anagrafica, inquadramento } = scheda;
    if (anagrafica && inquadramento) {
        gruppi.push({ titolo: 'Dati personali', voci: [
            dato('Codice fiscale', anagrafica.codiceFiscale),
            dato('Nato a', inquadramento.luogoNascita),
            dato('Il', formattaData(inquadramento.dataNascita))] });
        gruppi.push({ titolo: 'Inquadramento', voci: [
            dato('Contratto', CONTRATTI[inquadramento.contratto]),
            dato('Livello', inquadramento.livello),
            dato('Costo orario lordo', formattaEuro(inquadramento.costoOrario))] });
        gruppi.push({ titolo: 'Figure professionali e ore', voci: [
            ...(scheda.figure ?? []).map(({ nome, ore }) => dato(nome, formattaNumero(ore))),
            dato('Ore nel trimestre', formattaNumero(scheda.ore))] });
    }
    for (const { gruppo, titolo, voci } of GRUPPI) {
        const valori = scheda.attivita?.[gruppo] ?? {};
        const righe = voci.map(({ campo, etichetta }) => dato(etichetta, formattaNumero(valori[campo])));
        if (gruppo === 'destinatari') {
            righe.push(dato('Totale', formattaNumero((valori.donne ?? 0) + (valori.uomini ?? 0))));
        }
        gruppi.push({ titolo, voci: righe });
    }
    return gruppi;
}
