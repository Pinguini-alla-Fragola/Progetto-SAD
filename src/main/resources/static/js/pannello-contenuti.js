import { el, elSvg } from './dom.js';

/**
 * Pezzi comuni degli elenchi con pannello laterale: la riga compatta che apre il dettaglio e i blocchi del dettaglio
 * (fatti in testa, esito, tappe, appuntamento, dati). Gli elenchi degli avvisi, dell'archivio e degli account li
 * compongono allo stesso modo, così le pagine si somigliano.
 */

/** Icona dello sprite comune, decorativa: il testo accanto dice già cosa significa. */
export function icona(nome) {
    const svg = elSvg('svg', { class: 'icon', 'aria-hidden': 'true' });
    svg.append(elSvg('use', { href: '/img/icons.svg#' + nome }));
    return svg;
}

const testoONodo = contenuto => typeof contenuto === 'string' ? el('span', contenuto) : contenuto;

/**
 * Riga compatta di un elenco: un pallino, il titolo con una riga sotto, una fase e un'ora, e la freccia del dettaglio.
 * Tutta la riga è un pulsante che apre il pannello.
 *
 * @param {object} riga
 * @param {string} riga.titolo testo principale, per esempio la misura
 * @param {string} [riga.sotto] riga secondaria, per esempio «Caserta · Persona»
 * @param {string | Node} [riga.fase] colonna centrale; sugli schermi stretti compare solo se è in rilievo
 * @param {boolean} [riga.rilievo] fase da notare, per esempio un appuntamento perso: resta visibile ovunque
 * @param {string | Node} [riga.quando] colonna a destra, di solito un'ora o uno stato
 * @param {'nuovo' | 'ok' | 'attesa' | 'no' | 'spento'} [riga.punto] colore del pallino; senza, il pallino non c'è
 * @param {string} [riga.descrizione] testo per chi usa un lettore di schermo prima del titolo, per esempio «Da leggere.»
 * @param {(pulsante: HTMLButtonElement) => void} riga.apri chiamata al clic con il pulsante, che il pannello segna
 * @returns {HTMLElement} voce dell'elenco con il pulsante dentro
 */
export function rigaCompatta({ titolo, sotto, fase, rilievo = false, quando, punto, descrizione, apri }) {
    const voce = el('div', null, 'riga-compatta');
    const pulsante = el('button', null, 'riga-compatta-apri');
    pulsante.type = 'button';
    if (punto === 'nuovo') pulsante.classList.add('riga-evidente');
    const pallino = el('span', null, 'riga-punto');
    if (punto) pallino.dataset.punto = punto;
    const testo = el('span', null, 'riga-testo');
    if (descrizione) testo.append(el('span', descrizione + ' ', 'sr-only'));
    testo.append(el('strong', titolo));
    if (sotto) testo.append(el('span', sotto, 'riga-sotto'));
    const colonnaFase = el('span', null, 'riga-fase');
    if (fase != null) colonnaFase.append(testoONodo(fase));
    if (rilievo) colonnaFase.classList.add('riga-rilievo');
    const colonnaQuando = el('span', null, 'riga-quando');
    if (quando != null) colonnaQuando.append(testoONodo(quando));
    const freccia = icona('chevron');
    freccia.classList.add('riga-freccia');
    pulsante.append(pallino, testo, colonnaFase, colonnaQuando, freccia);
    pulsante.addEventListener('click', () => apri(pulsante));
    voce.append(pulsante);
    return voce;
}

/**
 * Fatti in testa al dettaglio, ognuno con la sua icona: comune, OPT, destinatario.
 *
 * @param {Array<[string, string | null | undefined]>} voci coppie icona e testo; quelle senza testo non compaiono
 */
export function fattiPannello(voci) {
    const elenco = el('ul', null, 'pannello-fatti');
    for (const [nome, testo] of voci) {
        if (!testo) continue;
        const voce = el('li');
        voce.append(icona(nome), el('span', testo));
        elenco.append(voce);
    }
    return elenco;
}

/**
 * Riquadro dell'esito, per esempio «Annullata dall'OPT il 21 nov alle 00:36» con il motivo sotto.
 *
 * @param {object} esito
 * @param {'no' | 'ok' | 'attesa'} esito.tono rosso, verde o ambra
 * @param {string} esito.titolo prima riga, in grassetto
 * @param {string} [esito.icona] icona della prima riga
 * @param {string} [esito.testo] riga sotto, per esempio il motivo
 */
export function esitoPannello({ tono, titolo, icona: nome = tono === 'ok' ? 'check' : 'close', testo }) {
    const riquadro = el('div', null, 'pannello-esito');
    riquadro.dataset.tono = tono;
    const prima = el('p', null, 'pannello-esito-titolo');
    prima.append(icona(nome), el('span', titolo));
    riquadro.append(prima);
    if (testo) riquadro.append(el('p', testo, 'pannello-esito-testo'));
    return riquadro;
}

/** Titoletto di una sezione del dettaglio, per esempio «Era arrivata a». */
export function sezionePannello(testo) {
    return el('p', testo, 'pannello-sezione');
}

/**
 * Tappe della pratica fino all'esito: le raggiunte sono piene, l'ultima ha il colore dell'esito.
 *
 * @param {string[]} tappe nomi delle tappe nell'ordine
 * @param {number} raggiunte quante tappe la pratica ha passato prima dell'esito
 * @param {string} esito nome dell'ultima tappa, per esempio «Annullata»
 */
export function tappePannello(tappe, raggiunte, esito) {
    const elenco = el('ol', null, 'pannello-tappe');
    tappe.forEach((nome, indice) => {
        const voce = el('li', nome);
        if (indice < raggiunte) voce.dataset.tappa = 'fatta';
        elenco.append(voce);
    });
    const ultima = el('li', esito);
    ultima.dataset.tappa = 'esito';
    ultima.setAttribute('aria-current', 'step');
    elenco.append(ultima);
    return elenco;
}

/**
 * Appuntamento con il giorno in evidenza. Barrato quando non vale più.
 *
 * @param {object} appuntamento
 * @param {string} appuntamento.giorno numero del giorno
 * @param {string} appuntamento.quando data e ora per esteso
 * @param {string} [appuntamento.dove] luogo o modalità
 * @param {boolean} [appuntamento.valido] {@code false} se l'appuntamento è saltato
 */
export function appuntamentoPannello({ giorno, quando, dove, valido = true }) {
    const riquadro = el('div', null, 'pannello-appuntamento');
    if (!valido) riquadro.dataset.saltato = '';
    const segno = el('span', giorno, 'pannello-giorno');
    segno.setAttribute('aria-hidden', 'true');
    riquadro.append(segno, el('strong', quando));
    if (!valido) riquadro.append(el('span', 'Non vale più', 'sr-only'));
    if (dove) riquadro.append(el('span', dove));
    return riquadro;
}

/**
 * Dati su due colonne, per esempio «Inviata» ed «Erogatore».
 *
 * @param {Array<[string, string | null | undefined]>} voci coppie etichetta e valore; quelle senza valore non compaiono
 */
export function datiPannello(voci) {
    const elenco = el('dl', null, 'pannello-dati');
    for (const [etichetta, valore] of voci) {
        if (!valore) continue;
        const coppia = el('div');
        coppia.append(el('dt', etichetta), el('dd', valore));
        elenco.append(coppia);
    }
    return elenco;
}
