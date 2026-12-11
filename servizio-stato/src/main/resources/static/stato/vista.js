/**
 * Costruttori di vista comuni alla pagina pubblica e alla pagina di gestione: elementi, etichette di stato, schede di
 * eventi e testi degli stati. Modulo senza stato: legge `document` solo quando costruisce un nodo.
 */
export const FUSO_PREDEFINITO = 'Europe/Rome';

export const SERVIZIO = {
    OPERATIVO: ['Operativo', 'ok'],
    DEGRADATO: ['Rallentato', 'attenzione'],
    NON_DISPONIBILE: ['Non disponibile', 'guasto'],
    IN_MANUTENZIONE: ['In manutenzione', 'manutenzione'],
    SCONOSCIUTO: ['Stato non rilevato', 'ignoto']
};
export const IMPATTO = {
    MINORE: ['Impatto minore', 'attenzione'],
    RILEVANTE: ['Impatto rilevante', 'attenzione'],
    CRITICO: ['Impatto critico', 'guasto']
};
export const MANUTENZIONE = {
    PROGRAMMATA: ['Programmata', 'programmata'],
    IN_CORSO: ['In corso', 'manutenzione'],
    CONCLUSA: ['Conclusa', 'ok']
};

export const el = (tag, testo, classe) => {
    const nodo = document.createElement(tag);
    if (testo != null) nodo.textContent = String(testo);
    if (classe) nodo.className = classe;
    return nodo;
};

/** Testo e tono di uno stato; uno stato sconosciuto si mostra com'è, con il tono neutro. */
export const statoDi = (mappa, valore) => mappa[valore] ?? [valore ?? 'Stato non rilevato', 'ignoto'];

const SVG = 'http://www.w3.org/2000/svg';

/** Segno grafico dello stato, dai simboli della pagina: la forma cambia insieme al tono. */
export function segno(tono) {
    const svg = document.createElementNS(SVG, 'svg');
    svg.setAttribute('class', 'segno');
    svg.setAttribute('aria-hidden', 'true');
    svg.setAttribute('focusable', 'false');
    const uso = document.createElementNS(SVG, 'use');
    uso.setAttribute('href', `#segno-${tono}`);
    svg.append(uso);
    return svg;
}

/** Etichetta di stato: segno e testo insieme, il colore è solo un rinforzo. */
export function etichetta([testo, tono]) {
    const nodo = el('span', null, 'etichetta');
    nodo.dataset.tono = tono;
    nodo.append(segno(tono), el('span', testo));
    return nodo;
}

/** Nomi dei servizi indicati, nell'ordine ricevuto; un identificativo sconosciuto resta com'è. */
export function nomiServizi(componenti, ids) {
    const nomi = new Map((componenti ?? []).map(componente => [componente.id, componente.nome]));
    return (ids ?? []).map(id => nomi.get(id) ?? id).join(', ');
}

/** Elenco termine e valore; le coppie senza valore non compaiono. */
export function fatti(coppie) {
    const lista = el('dl', null, 'fatti');
    for (const [termine, valore] of coppie) {
        if (valore == null || valore === '') continue;
        const coppia = el('div');
        const descrizione = el('dd');
        descrizione.append(valore);
        coppia.append(el('dt', termine), descrizione);
        lista.append(coppia);
    }
    return lista;
}

/** Aggiornamenti dal più recente; {@code tempo} costruisce il nodo dell'orario di ciascuno. */
export function cronologia(aggiornamenti, tempo) {
    const elenco = el('ol', null, 'cronologia');
    const ordinati = [...(aggiornamenti ?? [])].sort((a, b) => Date.parse(b.pubblicatoIl) - Date.parse(a.pubblicatoIl));
    elenco.append(...ordinati.map(aggiornamento => {
        const voce = el('li');
        voce.append(tempo(aggiornamento.pubblicatoIl), el('p', aggiornamento.testo));
        return voce;
    }));
    return elenco;
}

/** Scheda di un evento: titolo con l'etichetta di stato, poi i contenuti indicati. */
export function scheda(titolo, stato, ...contenuti) {
    const nodo = el('article', null, 'scheda');
    const testata = el('header', null, 'scheda-testata');
    testata.append(el('h3', titolo), etichetta(stato));
    nodo.append(testata, ...contenuti);
    return nodo;
}

/** Stato di un incidente: risolto, oppure il suo impatto. */
export const statoIncidente = incidente => incidente.risoltoIl ? ['Risolto', 'ok']
    : IMPATTO[incidente.impatto] ?? ['In corso', 'guasto'];

/** Le schede, o il testo che dice che non ce ne sono. */
export function riempi(contenitore, schede, vuoto) {
    contenitore.replaceChildren(...(schede.length ? schede : [el('p', vuoto, 'vuoto')]));
}
