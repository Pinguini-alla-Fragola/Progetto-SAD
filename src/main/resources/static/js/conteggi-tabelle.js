import { el } from './dom.js';

/** Cella etichetta/valore delle righe a griglia, con un sottotitolo facoltativo. */
export function creaCellaTesto(etichetta, valore, inGrassetto = false, sottotitolo = '') {
    const cella = el('div', null, 'account-cell');
    cella.append(el('span', etichetta, 'cell-label'), el(inGrassetto ? 'strong' : 'span', valore ?? ''));
    if (sottotitolo) cella.append(el('p', sottotitolo, 'picus-meta'));
    return cella;
}

/**
 * Tabella con le misure a sinistra e le loro voci con il valore a destra.
 *
 * @param {Iterable<[unknown, {voce: string, valore: unknown}[]]>} misure voci raggruppate per misura
 * @param {object} opzioni
 * @param {string} opzioni.etichetta nome accessibile della tabella
 * @param {string} opzioni.colonnaValore intestazione dell'ultima colonna
 * @param {string} [opzioni.classeMisura] classe di ogni gruppo di righe
 * @param {(misuraId: unknown) => string} opzioni.nomeMisura
 * @param {(codice: string) => string} opzioni.nomeVoce
 */
export function creaTabellaMisure(misure, { etichetta, colonnaValore, classeMisura, nomeMisura, nomeVoce }) {
    const tabella = el('table', null, 'conteggi-tabella');
    tabella.setAttribute('aria-label', etichetta);
    const intestazione = el('thead');
    const titoli = el('tr');
    for (const titolo of ['Misura', 'Voce', colonnaValore]) {
        const cella = el('th', titolo);
        cella.scope = 'col';
        titoli.append(cella);
    }
    intestazione.append(titoli);
    tabella.append(intestazione);
    for (const [misuraId, voci] of misure) {
        const corpo = el('tbody', null, classeMisura);
        voci.forEach((voce, indice) => {
            const riga = el('tr');
            if (indice === 0) {
                const misura = el('th', nomeMisura(misuraId));
                misura.scope = 'rowgroup';
                misura.rowSpan = voci.length;
                riga.append(misura);
            }
            riga.append(el('td', nomeVoce(voce.voce)), el('td', voce.valore ?? ''));
            corpo.append(riga);
        });
        tabella.append(corpo);
    }
    return tabella;
}

/** Raggruppa i conteggi ricevuti per organizzazione e, dentro, per misura, mantenendo l'ordine di arrivo. */
export function raggruppaPerOpt(dati) {
    const perOpt = new Map();
    for (const { optId, conteggio } of dati || []) {
        if (!perOpt.has(optId)) perOpt.set(optId, new Map());
        const misure = perOpt.get(optId);
        if (!misure.has(conteggio.misuraId)) misure.set(conteggio.misuraId, []);
        misure.get(conteggio.misuraId).push(conteggio);
    }
    return perOpt;
}

/**
 * Somma i conteggi dichiarati dalle OPT, distinti per misura e voce: le voci si sovrappongono e non si sommano
 * tra loro. BigInt mantiene esatti anche i valori ricevuti come testo.
 *
 * @returns {Map<unknown, Map<string, bigint>>}
 */
export function sommaPerMisuraEVoce(dati) {
    const misure = new Map();
    for (const { conteggio: { misuraId, voce, valore } } of dati || []) {
        if (!misure.has(misuraId)) misure.set(misuraId, new Map());
        const voci = misure.get(misuraId);
        voci.set(voce, (voci.get(voce) ?? 0n) + BigInt(valore));
    }
    return misure;
}
