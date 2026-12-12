import { api } from './area-client.js';
import { misuraLimite } from './campi-testo.js';
import { el } from './dom.js';
import { messaggioErrore } from './esiti-form.js';

/**
 * Editor del testo delle comunicazioni: una barra di formattazione sopra il campo, che scrive Markdown, e la scheda
 * «Anteprima» con il testo come lo leggeranno i destinatari, reso dal server (TestoComunicazione). Ogni pulsante
 * cambia il testo come una scrittura: Ctrl+Z la annulla. Una modifica che porterebbe il testo oltre il limite del campo
 * non si fa, e chi scrive lo legge sotto il campo. Le funzioni che calcolano le modifiche sono pure, così i test le
 * provano senza pagina.
 */

const ANTEPRIMA = '/api/comunicazioni/anteprima';
const SEGNO_IN_RIGA = { grassetto: '**', corsivo: '_', codice: '`' };
/** Segni di un elenco a inizio riga: puntato, numerato o di cose da fare. */
const ELENCO = /^\s*(?:[-*+]\s+\[[ xX]\]\s+|[-*+]\s+|\d+[.)]\s+)/;
const TITOLO = /^\s*#{1,6}\s+/;
const INDIRIZZO = /^(?:https?:\/\/|mailto:)\S+$/i;
/** Recinto di un blocco di codice: l'apertura può dire il linguaggio, la chiusura no. */
const APERTURA = /^ {0,3}```[^`]*$/;
const CHIUSURA = /^ {0,3}```\s*$/;
/** Lettere e cifre di una parola, accenti compresi: col cursore dentro, i comandi in riga prendono la parola intera. */
const LETTERA = /^[\p{L}\p{N}\p{M}]$/u;
const IN_RIGA = new Set(['grassetto', 'corsivo', 'codice', 'collegamento']);
/** Comandi a inizio riga: il segno da aggiungere, come riconoscerlo e quali segni prende il suo posto. */
const RIGHE = {
    titolo: { segno: () => '### ', gia: /^\s*###\s+/, sostituisce: TITOLO, separa: false },
    citazione: { segno: () => '> ', gia: /^\s*>\s?/, sostituisce: null, separa: true },
    puntato: { segno: () => '- ', gia: /^\s*[-*+]\s+(?!\[[ xX]\]\s)/, sostituisce: ELENCO, separa: true },
    numerato: { segno: numero => `${numero + 1}. `, gia: /^\s*\d+[.)]\s+/, sostituisce: ELENCO, separa: true },
    attivita: { segno: () => '- [ ] ', gia: /^\s*[-*+]\s+\[[ xX]\]\s+/, sostituisce: ELENCO, separa: true }
};
/** Scorciatoie da tastiera, come negli editor più comuni: Ctrl (o ⌘) con la lettera. */
const SCORCIATOIE = { b: 'grassetto', i: 'corsivo', e: 'codice', k: 'collegamento' };
/**
 * Con Ctrl (o ⌘) e Maiuscole, come su GitHub: 7 per l'elenco numerato, 8 per il puntato, il punto per la citazione.
 * Conta il tasto premuto, non il carattere, che con Maiuscole cambia da una tastiera all'altra.
 */
const SCORCIATOIE_MAIUSCOLE = { Digit7: 'numerato', Digit8: 'puntato', Period: 'citazione' };
const NUMERO = new Intl.NumberFormat('it-IT');

/**
 * Una modifica del testo: il tratto [da, a) diventa {@code testo}, poi resta selezionato [inizio, fine] del testo nuovo.
 *
 * @typedef {{da: number, a: number, testo: string, inizio: number, fine: number}} Modifica
 */

/** Grassetto, corsivo e codice in riga: il segno va intorno alla selezione, o si toglie se c'è già. */
function avvolgi(valore, inizio, fine, segno) {
    const scelto = valore.slice(inizio, fine);
    const lungo = segno.length;
    if (valore.slice(inizio - lungo, inizio) === segno && valore.slice(fine, fine + lungo) === segno) {
        return { da: inizio - lungo, a: fine + lungo, testo: scelto, inizio: inizio - lungo, fine: fine - lungo };
    }
    if (scelto.length > 2 * lungo && scelto.startsWith(segno) && scelto.endsWith(segno)) {
        const interno = scelto.slice(lungo, -lungo);
        return { da: inizio, a: fine, testo: interno, inizio, fine: inizio + interno.length };
    }
    // Gli spazi ai bordi della selezione (un doppio clic li prende) restano fuori dal segno, che altrimenti non vale.
    const [prima] = scelto.match(/^\s*/);
    const nucleo = scelto.slice(prima.length).trimEnd();
    const dopo = scelto.slice(prima.length + nucleo.length);
    const testo = prima + segno + nucleo + segno + dopo;
    const partenza = inizio + prima.length + lungo;
    return { da: inizio, a: fine, testo, inizio: partenza, fine: partenza + nucleo.length };
}

/** Le righe toccate dalla selezione, intere; una selezione che finisce a capo non prende la riga dopo. */
function righeScelte(valore, inizio, fine) {
    const da = valore.lastIndexOf('\n', inizio - 1) + 1;
    const ultima = fine > inizio && valore[fine - 1] === '\n' ? fine - 1 : fine;
    const capo = valore.indexOf('\n', ultima);
    return { da, a: capo < 0 ? valore.length : capo };
}

/** Riga vuota prima e dopo un blocco nuovo, perché non si fonda con il paragrafo vicino. */
function margini(valore, da, a) {
    const prima = da > 0 && !valore.slice(0, da).endsWith('\n\n') ? '\n' : '';
    const dopo = a < valore.length && !valore.slice(a).startsWith('\n\n') ? '\n' : '';
    return { prima, dopo };
}

/** Titolo, citazione ed elenchi: il segno va all'inizio di ogni riga scelta, o si toglie se c'è già su tutte. */
function aInizioRiga(valore, inizio, fine, comando) {
    const { segno, gia, sostituisce, separa } = RIGHE[comando];
    const { da, a } = righeScelte(valore, inizio, fine);
    const righe = valore.slice(da, a).split('\n');
    const piene = righe.filter(riga => riga.trim());
    if (piene.length && piene.every(riga => gia.test(riga))) {
        const testo = righe.map(riga => riga.replace(gia, '')).join('\n');
        return { da, a, testo, inizio: da, fine: da + testo.length };
    }
    const daSegnare = piene.length ? riga => riga.trim() : () => true;
    let numero = 0;
    const segnate = righe.map(riga => {
        if (!daSegnare(riga)) return riga;
        const pulita = sostituisce ? riga.replace(sostituisce, '') : riga;
        return segno(numero++) + pulita;
    }).join('\n');
    const { prima, dopo } = separa ? margini(valore, da, a) : { prima: '', dopo: '' };
    const partenza = da + prima.length;
    const arrivo = partenza + segnate.length;
    return { da, a, testo: prima + segnate + dopo, inizio: inizio === fine ? arrivo : partenza, fine: arrivo };
}

/**
 * Toglie il recinto ``` intorno alle righe scelte, sia quando lo si è scelto insieme a loro sia quando sta sulle righe
 * appena sopra e sotto, come lo lascia la barra: righe e selezione restano.
 *
 * @returns {Modifica | null} null se le righe non sono recintate
 */
function senzaRecinto(valore, inizio, fine, da, a) {
    const righe = valore.slice(da, a).split('\n');
    if (righe.length > 2 && APERTURA.test(righe[0]) && CHIUSURA.test(righe.at(-1))) {
        const testo = righe.slice(1, -1).join('\n');
        return { da, a, testo, inizio: da, fine: da + testo.length };
    }
    if (da < 2 || valore[a] !== '\n') return null;
    const sopra = valore.lastIndexOf('\n', da - 2) + 1;
    const capo = valore.indexOf('\n', a + 1);
    const sotto = capo < 0 ? valore.length : capo;
    if (!APERTURA.test(valore.slice(sopra, da - 1)) || !CHIUSURA.test(valore.slice(a + 1, sotto))) return null;
    const spostamento = da - sopra;
    return { da: sopra, a: sotto, testo: valore.slice(da, a), inizio: inizio - spostamento, fine: fine - spostamento };
}

/** Codice: in riga per una selezione su una riga, recintato da ``` per più righe; ripetuto, toglie il recinto. */
function codice(valore, inizio, fine) {
    const scelto = valore.slice(inizio, fine);
    if (!scelto.includes('\n')) return avvolgi(valore, inizio, fine, SEGNO_IN_RIGA.codice);
    const { da, a } = righeScelte(valore, inizio, fine);
    const recintato = senzaRecinto(valore, inizio, fine, da, a);
    if (recintato) return recintato;
    const blocco = valore.slice(da, a);
    const { prima, dopo } = margini(valore, da, a);
    const testo = `${prima}\`\`\`\n${blocco}\n\`\`\`${dopo}`;
    const partenza = da + prima.length + 4;
    return { da, a, testo, inizio: partenza, fine: partenza + blocco.length };
}

/**
 * Collegamento: il testo scelto diventa [testo](url) con «url» selezionato, da sostituire con l'indirizzo. Se la
 * selezione è già un indirizzo, diventa [](indirizzo) con il cursore tra le parentesi quadre, dove va il testo.
 */
function collegamento(valore, inizio, fine) {
    const scelto = valore.slice(inizio, fine);
    if (INDIRIZZO.test(scelto.trim())) {
        return { da: inizio, a: fine, testo: `[](${scelto.trim()})`, inizio: inizio + 1, fine: inizio + 1 };
    }
    const testo = `[${scelto}](url)`;
    if (!scelto) return { da: inizio, a: fine, testo, inizio: inizio + 1, fine: inizio + 1 };
    const url = inizio + scelto.length + 3;
    return { da: inizio, a: fine, testo, inizio: url, fine: url + 3 };
}

/** Il carattere che finisce in {@code indice}, intero anche se fuori dal piano di base (due unità UTF-16). */
function carattereFinoA(valore, indice) {
    const basso = valore.charCodeAt(indice - 1);
    const coppia = indice > 1 && basso >= 0xDC00 && basso <= 0xDFFF && /[\uD800-\uDBFF]/.test(valore[indice - 2]);
    return valore.slice(indice - (coppia ? 2 : 1), indice);
}

/**
 * {@return la parola intorno al cursore, come [inizio, fine]}: solo con lettere o cifre da entrambi i lati, cioè col
 * cursore dentro una parola. Altrimenti (campo vuoto, spazi, inizio o fine di parola) il cursore resta com'è.
 */
function parolaIntorno(valore, cursore) {
    const carattereDa = indice => (indice < valore.length ? String.fromCodePoint(valore.codePointAt(indice)) : '');
    const lettera = carattere => LETTERA.test(carattere);
    if (!lettera(carattereFinoA(valore, cursore)) || !lettera(carattereDa(cursore))) return [cursore, cursore];
    let inizio = cursore;
    while (lettera(carattereFinoA(valore, inizio))) inizio -= carattereFinoA(valore, inizio).length;
    let fine = cursore;
    while (lettera(carattereDa(fine))) fine += carattereDa(fine).length;
    return [inizio, fine];
}

/**
 * {@return la modifica che un pulsante della barra fa al testo}: senza selezione, grassetto, corsivo, codice e
 * collegamento prendono la parola in cui sta il cursore.
 *
 * @param {string} comando titolo, grassetto, corsivo, citazione, codice, collegamento, puntato, numerato o attivita
 * @param {string} valore testo del campo
 * @param {number} inizio inizio della selezione
 * @param {number} fine fine della selezione
 * @returns {Modifica}
 */
export function formatta(comando, valore, inizio, fine = inizio) {
    if (inizio === fine && IN_RIGA.has(comando)) [inizio, fine] = parolaIntorno(valore, inizio);
    if (comando === 'codice') return codice(valore, inizio, fine);
    if (comando === 'collegamento') return collegamento(valore, inizio, fine);
    if (comando in SEGNO_IN_RIGA) return avvolgi(valore, inizio, fine, SEGNO_IN_RIGA[comando]);
    if (comando in RIGHE) return aInizioRiga(valore, inizio, fine, comando);
    throw new Error(`Comando di formattazione sconosciuto: ${comando}`);
}

/**
 * Un indirizzo incollato su un testo selezionato fa un collegamento, come nei commenti di GitHub: il testo resta
 * l'etichetta, gli spazi ai bordi restano fuori e il cursore va dopo il collegamento. Le parentesi tonde
 * dell'indirizzo si codificano, così non chiudono la destinazione.
 *
 * @param {string} incollato testo degli appunti
 * @returns {Modifica | null} null se l'incolla resta quello del browser: niente selezione, una selezione su più righe
 *     o che è già un indirizzo, oppure appunti che non sono un indirizzo http, https o mailto
 */
export function incollaCollegamento(valore, inizio, fine, incollato = '') {
    const indirizzo = incollato.trim();
    const scelto = valore.slice(inizio, fine);
    const etichetta = scelto.trim();
    if (!etichetta || scelto.includes('\n') || INDIRIZZO.test(etichetta) || !INDIRIZZO.test(indirizzo)) return null;
    const da = inizio + scelto.length - scelto.trimStart().length;
    const testo = `[${etichetta}](${indirizzo.replaceAll('(', '%28').replaceAll(')', '%29')})`;
    return { da, a: da + etichetta.length, testo, inizio: da + testo.length, fine: da + testo.length };
}

/**
 * Invio dentro un elenco: la riga nuova riprende il segno, con il numero dopo per un elenco numerato e la casella vuota
 * per uno di cose da fare. Su una voce ancora vuota l'invio chiude l'elenco togliendone il segno.
 *
 * @returns {Modifica | null} null se il cursore non è in una voce di elenco: l'invio resta quello del browser
 */
export function continuaElenco(valore, cursore) {
    const da = valore.lastIndexOf('\n', cursore - 1) + 1;
    const capo = valore.indexOf('\n', cursore);
    const riga = valore.slice(da, capo < 0 ? valore.length : capo);
    const segno = riga.match(/^(\s*)(?:([-*+])\s+\[[ xX]\]\s+|([-*+])\s+|(\d+)([.)])\s+)/);
    if (!segno || cursore - da < segno[0].length) return null;
    if (!riga.slice(segno[0].length).trim()) {
        return { da, a: da + riga.length, testo: '', inizio: da, fine: da };
    }
    const [, rientro, casella, punto, numero, separatore] = segno;
    let nuovo = `${punto}`;
    if (casella) nuovo = `${casella} [ ]`;
    if (numero) nuovo = `${Number(numero) + 1}${separatore}`;
    const testo = `\n${rientro}${nuovo} `;
    return { da: cursore, a: cursore, testo, inizio: cursore + testo.length, fine: cursore + testo.length };
}

/**
 * Scrive la modifica come se l'avesse digitata chi scrive, così Ctrl+Z la annulla e il contatore dei caratteri si
 * aggiorna. Dove il browser non lo permette la sostituisce nel campo e avvisa con un evento input. Il limite del campo
 * lo controlla prima chi chiama ({@link fuoriLimite}).
 */
export function applica(campo, modifica, documento = globalThis.document) {
    campo.focus();
    campo.setSelectionRange(modifica.da, modifica.a);
    // Il ripiego scatta solo se il browser non ha scritto niente: dopo una scrittura riuscita il testo può già essere
    // cambiato da chi ascolta l'input, e rimetterci mano lo rovinerebbe.
    const prima = campo.value;
    let scritta = false;
    try {
        scritta = documento.execCommand?.('insertText', false, modifica.testo) === true && campo.value !== prima;
    } catch {
        scritta = false;
    }
    if (!scritta) {
        campo.setRangeText(modifica.testo, modifica.da, modifica.a, 'end');
        campo.dispatchEvent(new Event('input', { bubbles: true }));
    }
    campo.setSelectionRange(modifica.inizio, modifica.fine);
}

/**
 * {@return l'avviso se la modifica porterebbe il testo oltre il limite del campo, o null se entra}: la modifica non va
 * fatta, perché il limite la taglierebbe a metà.
 */
export function fuoriLimite(campo, modifica) {
    const valore = campo.value.slice(0, modifica.da) + modifica.testo + campo.value.slice(modifica.a);
    const { massimo, oltre } = misuraLimite(campo, valore);
    if (!oltre) return null;
    const caratteri = oltre === 1 ? 'un carattere' : `${NUMERO.format(oltre)} caratteri`;
    return `Formattazione non applicata: il testo supererebbe di ${caratteri} il limite di ${NUMERO.format(massimo)}.`
        + ' Accorcia il testo e riprova.';
}

/** Sul Mac le scorciatoie si fanno con ⌘: suggerimenti e aria-keyshortcuts lo dicono. */
function scorciatoieDelMac(contenitore, piattaforma) {
    if (!/mac|iphone|ipad/i.test(piattaforma ?? '')) return;
    for (const pulsante of contenitore.querySelectorAll('[aria-keyshortcuts]')) {
        pulsante.setAttribute('aria-keyshortcuts', pulsante.getAttribute('aria-keyshortcuts').replace('Control+', 'Meta+'));
        pulsante.title = pulsante.title.replace('Ctrl+Maiusc+', '⇧⌘').replace('Ctrl+', '⌘');
    }
}

/** I pulsanti della barra si scorrono con le frecce: uno solo alla volta è raggiungibile con Tab. */
function scorriBarra(barra) {
    const pulsanti = () => [...barra.querySelectorAll('button')];
    pulsanti().forEach((pulsante, indice) => { pulsante.tabIndex = indice === 0 ? 0 : -1; });
    barra.addEventListener('keydown', evento => {
        const elenco = pulsanti();
        const attuale = elenco.indexOf(evento.target);
        if (attuale < 0) return;
        const passi = { ArrowRight: attuale + 1, ArrowLeft: attuale - 1, Home: 0, End: elenco.length - 1 };
        if (!(evento.key in passi)) return;
        evento.preventDefault();
        const prossimo = elenco[(passi[evento.key] + elenco.length) % elenco.length];
        elenco.forEach(pulsante => { pulsante.tabIndex = pulsante === prossimo ? 0 : -1; });
        prossimo.focus();
    });
}

/** {@return i nodi dell'HTML dell'anteprima}: il server l'ha già reso sicuro, come nella pagina della comunicazione. */
function nodiAnteprima(html, documento) {
    const modello = documento.createElement('template');
    modello.innerHTML = html;
    return modello.content;
}

/**
 * {@return l'avviso per i collegamenti che il server ha tolto, o null se non ce ne sono}: senza un indirizzo
 * {@code https://}, {@code http://} o {@code mailto:} completo (per esempio con «url» lasciato dalla barra o senza il
 * nome del sito) restano testo.
 */
export function avvisoCollegamenti(nonValidi = []) {
    if (!nonValidi.length) return null;
    const nomi = nonValidi.map(testo => `«${testo}»`).join(', ');
    const soggetto = nonValidi.length === 1 ? `Il collegamento ${nomi} non ha` : `I collegamenti ${nomi} non hanno`;
    const lettura = nonValidi.length === 1 ? 'si leggerà come testo' : 'si leggeranno come testo';
    return `${soggetto} un indirizzo valido e ${lettura}: scrivi tra le parentesi tonde un indirizzo completo che `
        + 'inizia con https://, http:// o mailto:, per esempio https://www.esempio.it/pagina.';
}

/**
 * Collega la barra, le scorciatoie e la scheda «Anteprima» al campo del testo. Inviando o svuotando il modulo si torna
 * a «Scrivi», dove gli errori del testo possono portare il fuoco sul campo.
 *
 * @param {HTMLElement} contenitore riquadro dell'editor, con [data-editor-testo]
 * @returns {{scrivi: () => void} | null} null se nella pagina l'editor non c'è
 */
export function collegaEditor(contenitore, { leggi = api, documento = globalThis.document } = {}) {
    const campo = contenitore?.querySelector('textarea');
    if (!campo) return null;
    const barra = contenitore.querySelector('[data-editor-barra]');
    const scrittura = contenitore.querySelector('[data-editor-scrittura]');
    const anteprima = contenitore.querySelector('[data-editor-anteprima]');
    const stato = contenitore.querySelector('[data-editor-stato]');
    const modi = [...contenitore.querySelectorAll('[data-editor-modo]')];
    let lettura = 0;
    let modo = 'scrivi';
    /** Dove si scriveva prima dell'anteprima: tornando a «Scrivi» si riprende da lì. */
    let posizione = null;
    // Sotto il campo, visibile e letto dal lettore di schermo: una formattazione che non entra nel limite.
    const limite = el('p', '', 'editor-limite');
    limite.setAttribute('role', 'status');
    scrittura?.append(limite);
    campo.addEventListener('input', () => { limite.textContent = ''; });

    /** Scrive la modifica se entra nel limite; altrimenti lascia testo, selezione e cronologia come sono e lo dice. */
    const scriviModifica = modifica => {
        const avviso = fuoriLimite(campo, modifica);
        limite.textContent = avviso ?? '';
        if (!avviso) applica(campo, modifica, documento);
    };
    const esegui = comando => {
        if (campo.disabled || campo.readOnly) return;
        scriviModifica(formatta(comando, campo.value, campo.selectionStart, campo.selectionEnd));
    };
    for (const pulsante of barra?.querySelectorAll('[data-formato]') ?? []) {
        pulsante.addEventListener('click', () => esegui(pulsante.dataset.formato));
    }
    if (barra) scorriBarra(barra);
    scorciatoieDelMac(contenitore, globalThis.navigator?.userAgentData?.platform ?? globalThis.navigator?.platform);
    campo.addEventListener('keydown', evento => {
        if (evento.isComposing || evento.altKey) return;
        const tasti = evento.shiftKey ? SCORCIATOIE_MAIUSCOLE[evento.code] : SCORCIATOIE[evento.key?.toLowerCase()];
        const comando = (evento.ctrlKey || evento.metaKey) && tasti;
        if (comando) {
            evento.preventDefault();
            esegui(comando);
            return;
        }
        if (evento.key !== 'Enter' || evento.shiftKey || evento.ctrlKey || evento.metaKey) return;
        if (campo.selectionStart !== campo.selectionEnd) return;
        const modifica = continuaElenco(campo.value, campo.selectionStart);
        if (!modifica) return;
        evento.preventDefault();
        scriviModifica(modifica);
    });
    campo.addEventListener('paste', evento => {
        if (campo.disabled || campo.readOnly) return;
        const incollato = evento.clipboardData?.getData('text/plain') ?? '';
        const modifica = incollaCollegamento(campo.value, campo.selectionStart, campo.selectionEnd, incollato);
        if (!modifica) return;
        evento.preventDefault();
        scriviModifica(modifica);
    });

    // In anteprima la barra resta al suo posto, spenta: sul telefono il riquadro non salta su e giù cambiando scheda.
    const segna = nuovo => {
        modo = nuovo;
        for (const pulsante of modi) pulsante.setAttribute('aria-pressed', String(pulsante.dataset.editorModo === modo));
        const inAnteprima = modo === 'anteprima';
        if (scrittura) scrittura.hidden = inAnteprima;
        for (const pulsante of barra?.querySelectorAll('button') ?? []) pulsante.disabled = inAnteprima;
        if (anteprima) anteprima.hidden = !inAnteprima;
    };
    /** Il lettore di schermo sente com'è andata l'anteprima, anche se il fuoco resta sul pulsante. */
    const annuncia = testo => { if (stato) stato.textContent = testo; };
    const scrivi = ({ fuoco = false } = {}) => {
        const ripresa = modo === 'anteprima' ? posizione : null;
        lettura++;
        segna('scrivi');
        anteprima?.replaceChildren();
        anteprima?.removeAttribute('aria-busy');
        annuncia('');
        if (!fuoco) return;
        campo.focus();
        if (!ripresa) return;
        campo.setSelectionRange(ripresa.inizio, ripresa.fine);
        campo.scrollTop = ripresa.scorrimento;
    };
    const mostraAnteprima = async () => {
        const numero = ++lettura;
        if (modo === 'scrivi') {
            posizione = { inizio: campo.selectionStart, fine: campo.selectionEnd, scorrimento: campo.scrollTop };
        }
        segna('anteprima');
        if (!campo.value.trim()) {
            const vuoto = 'Non c’è ancora niente da vedere: scrivi il testo in «Scrivi».';
            anteprima.removeAttribute('aria-busy');
            anteprima.replaceChildren(el('p', vuoto, 'editor-vuoto'));
            annuncia(vuoto);
            return;
        }
        anteprima.setAttribute('aria-busy', 'true');
        anteprima.replaceChildren(el('p', 'Caricamento dell’anteprima…', 'editor-vuoto'));
        annuncia('');
        try {
            const risposta = await leggi(ANTEPRIMA, { method: 'POST', body: { contenuto: campo.value } });
            if (numero !== lettura) return;
            const { html, collegamentiNonValidi } = risposta;
            const avviso = avvisoCollegamenti(collegamentiNonValidi);
            anteprima.replaceChildren(nodiAnteprima(html, documento));
            if (avviso) anteprima.prepend(el('p', avviso, 'picus-esito editor-avviso'));
            annuncia(avviso ? `Anteprima pronta. ${avviso}` : 'Anteprima pronta.');
        } catch (causa) {
            if (numero === lettura) {
                // Un testo che il server respinge riceve lo stesso messaggio dell'invio, sul campo del testo.
                const messaggio = causa?.campi?.contenuto
                    ?? messaggioErrore(causa, { rete: 'Riprova ad aprire l’anteprima.' });
                anteprima.replaceChildren(el('p', messaggio, 'picus-esito picus-errore'));
                annuncia(messaggio);
            }
        } finally {
            if (numero === lettura) anteprima.removeAttribute('aria-busy');
        }
    };
    for (const pulsante of modi) {
        pulsante.addEventListener('click', () => {
            if (pulsante.dataset.editorModo === 'anteprima') void mostraAnteprima();
            else scrivi({ fuoco: true });
        });
    }
    // Ctrl (o ⌘) con Maiuscole e P passa da «Scrivi» ad «Anteprima» e ritorno, come su GitHub, da qualunque punto
    // dell'editor. In anteprima il campo si nasconde: il fuoco va sul pulsante «Anteprima», non si perde.
    contenitore.addEventListener('keydown', evento => {
        if (evento.isComposing || evento.altKey || !evento.shiftKey || !(evento.ctrlKey || evento.metaKey)) return;
        if (evento.key?.toLowerCase() !== 'p') return;
        evento.preventDefault();
        if (modo === 'anteprima') {
            scrivi({ fuoco: true });
            return;
        }
        void mostraAnteprima();
        modi.find(pulsante => pulsante.dataset.editorModo === 'anteprima')?.focus();
    });
    const form = campo.form;
    form?.addEventListener('submit', () => scrivi());
    form?.addEventListener('reset', () => scrivi());
    segna('scrivi');
    return { scrivi, mostraAnteprima };
}
