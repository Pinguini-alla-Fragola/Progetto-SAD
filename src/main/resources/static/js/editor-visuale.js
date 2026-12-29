/**
 * Editor del testo delle comunicazioni, come in un programma di videoscrittura: si scrive direttamente e la barra mette
 * grassetto, corsivo ed elenchi (puntato o numerato, dallo stesso pulsante). Non serve conoscere il Markdown: il testo
 * si traduce in Markdown nel campo nascosto del modulo, che il server rende come prima. I link si riconoscono da soli.
 * Il testo si salva come bozza nel browser mentre si scrive e torna se la pagina si chiude per sbaglio, per sette giorni
 * o fino a «Esci».
 */
import { PREFISSO_BOZZA } from './area-client.js';

const INDIRIZZO = /^(?:https?:\/\/|www\.)[^\s<>]+[^\s<>.,;:!?)»"']$/i;
/** Segni che in Markdown cambierebbero il testo: chi scrive li vuole come caratteri. */
const SPECIALI_IN_RIGA = /([\\*_`[\]<>])/g;
const INIZIO_BLOCCO = /^(\s*)(#{1,6}\s|>|[-+*]\s|\d+[.)]\s)/;
const ATTESA_BOZZA = 500;
/** Durata di una bozza dall'ultima modifica: oltre, il testo non si ripropone e si cancella. */
export const DURATA_BOZZA = 7 * 24 * 60 * 60 * 1000;

const tag = nodo => nodo.nodeName?.toLowerCase() ?? '';
const blocco = nodo => ['p', 'div', 'ul', 'ol', 'li', 'h1', 'h2', 'h3', 'h4', 'h5', 'h6', 'blockquote', 'pre'].includes(tag(nodo));

function scappa(testo) {
    return testo.replace(SPECIALI_IN_RIGA, '\\$1');
}

/** Il testo di una riga in Markdown: grassetto e corsivo con i loro segni, i link come indirizzo, il resto protetto. */
function inRiga(nodo) {
    let testo = '';
    for (const figlio of nodo.childNodes ?? []) {
        if (figlio.nodeType === 3) {
            testo += scappa(figlio.textContent.replace(/ /g, ' '));
            continue;
        }
        const nome = tag(figlio);
        if (nome === 'br') testo += '\\\n';
        else if (nome === 'a') testo += figlio.textContent;
        else if (nome === 'b' || nome === 'strong') testo += segna(inRiga(figlio), '**');
        else if (nome === 'i' || nome === 'em') testo += segna(inRiga(figlio), '_');
        else testo += inRiga(figlio);
    }
    return testo;
}

/** Il segno va intorno alla parte scritta: gli spazi ai bordi restano fuori, altrimenti il Markdown non lo riconosce. */
function segna(testo, segno) {
    const nucleo = testo.trim();
    if (!nucleo) return testo;
    const prima = testo.slice(0, testo.indexOf(nucleo));
    const dopo = testo.slice(prima.length + nucleo.length);
    return prima + segno + nucleo + segno + dopo;
}

/** Una riga che il Markdown prenderebbe per un titolo, una citazione o un elenco resta testo semplice. */
const proteggiInizio = riga => riga.replace(INIZIO_BLOCCO, (_, spazi, segno) => (/^\d/.test(segno)
    ? spazi + segno.replace(/([.)])/, '\\$1')
    : spazi + '\\' + segno));

function righeElenco(elenco, numerato) {
    const voci = [...elenco.childNodes ?? []].filter(figlio => tag(figlio) === 'li');
    return voci.map((voce, indice) => (numerato ? `${indice + 1}. ` : '- ') + inRiga(voce).trim().replace(/\\\n/g, ' '))
        .join('\n');
}

/**
 * {@return il Markdown del contenuto dell'editor}: un paragrafo per blocco, separati da una riga vuota, elenchi con
 * «- » o «1. ». Il testo scritto fuori da un blocco (come lo lascia il browser) fa paragrafo da solo.
 */
export function inMarkdown(radice) {
    const blocchi = [];
    let sciolto = [];
    const chiudiSciolto = () => {
        if (!sciolto.length) return;
        const contenitore = { childNodes: sciolto };
        const testo = inRiga(contenitore).replace(/\\\n$/, '').trim();
        if (testo) blocchi.push(proteggiInizio(testo));
        sciolto = [];
    };
    for (const figlio of radice.childNodes ?? []) {
        if (!blocco(figlio)) {
            sciolto.push(figlio);
            continue;
        }
        chiudiSciolto();
        const nome = tag(figlio);
        if (nome === 'ul' || nome === 'ol') {
            const righe = righeElenco(figlio, nome === 'ol');
            if (righe) blocchi.push(righe);
            continue;
        }
        if ([...figlio.childNodes ?? []].some(blocco)) {
            const interno = inMarkdown(figlio);
            if (interno) blocchi.push(interno);
            continue;
        }
        const testo = inRiga(figlio).replace(/\\\n$/, '').trim();
        if (testo) blocchi.push(testo.split('\n').map(proteggiInizio).join('\n'));
    }
    chiudiSciolto();
    return blocchi.join('\n\n');
}

/** Stessa destinazione per l'indirizzo digitato e per quello recuperato dalla bozza. */
function collegamento(documento, indirizzo) {
    const link = documento.createElement('a');
    link.href = /^www\./i.test(indirizzo) ? 'https://' + indirizzo : indirizzo;
    return link;
}

/**
 * L'indirizzo occupa la parola fino alla punteggiatura finale e alle chiusure degli stili aperti.
 * Un trattino basso interno, o finale fuori dal corsivo, fa parte dell'indirizzo.
 */
function indirizzoInBozza(parola, livelli) {
    let fine = parola.length;
    // Leggendo da destra si incontra prima la chiusura dello stile più esterno.
    for (const { segno } of livelli) {
        if (segno && parola.endsWith(segno, fine)) fine -= segno.length;
        while (fine > 0 && /[.,;:!?)»"']/.test(parola[fine - 1])) fine--;
    }
    const indirizzo = parola.slice(0, fine);
    return INDIRIZZO.test(indirizzo) ? indirizzo : null;
}

/** Un delimitatore chiude lo stile corrente oppure ne apre uno dentro di esso. */
function cambiaStile(livelli, segno, documento) {
    if (livelli.at(-1).segno !== segno) {
        livelli.push({ segno, nodi: [] });
        return;
    }
    const stile = documento.createElement(segno === '**' ? 'strong' : 'em');
    stile.append(...livelli.pop().nodi);
    livelli.at(-1).nodi.push(stile);
}

/** Legge la bozza da sinistra a destra, consumando un link intero prima dei segni Markdown al suo interno. */
function nodiInRiga(testo, documento) {
    const livelli = [{ nodi: [] }];
    // La barra inversa di Maiusc+Invio resta per il passaggio successivo, come i delimitatori dopo il link.
    const regola = /\\\n|\\([\\*_`[\]<>#+\-.)])|\*\*|_|(?<=^|[\s_*])(?:https?:\/\/|www\.)[^\s<>\\]+(?=\s|\\\n|$)/gi;
    const scrivi = parte => {
        if (parte) livelli.at(-1).nodi.push(documento.createTextNode(parte));
    };
    let ultimo = 0;
    for (let trovato = regola.exec(testo); trovato; trovato = regola.exec(testo)) {
        scrivi(testo.slice(ultimo, trovato.index));
        const [parola, letterale] = trovato;
        if (letterale) scrivi(letterale);
        else if (parola === '\\\n') livelli.at(-1).nodi.push(documento.createElement('br'));
        else if (parola === '_' || parola === '**') cambiaStile(livelli, parola, documento);
        else {
            const indirizzo = indirizzoInBozza(parola, livelli);
            if (indirizzo) {
                const link = collegamento(documento, indirizzo);
                link.append(documento.createTextNode(indirizzo));
                livelli.at(-1).nodi.push(link);
                regola.lastIndex = trovato.index + indirizzo.length;
            } else scrivi(parola);
        }
        ultimo = regola.lastIndex;
    }
    scrivi(testo.slice(ultimo));
    // Un delimitatore senza chiusura resta testo, anche nelle bozze salvate da versioni precedenti.
    while (livelli.length > 1) {
        const { segno, nodi } = livelli.pop();
        scrivi(segno);
        livelli.at(-1).nodi.push(...nodi);
    }
    return livelli[0].nodi;
}

/** {@return i blocchi dell'editor per un testo scritto da {@link inMarkdown}}, per riprendere una bozza. */
export function daMarkdown(testo, documento = globalThis.document) {
    const blocchi = [];
    for (const parte of String(testo ?? '').split(/\n{2,}/)) {
        const righe = parte.split('\n');
        if (!parte.trim()) continue;
        const puntato = righe.every(riga => /^- /.test(riga));
        const numerato = righe.every(riga => /^\d+\. /.test(riga));
        if (puntato || numerato) {
            const elenco = documento.createElement(numerato ? 'ol' : 'ul');
            for (const riga of righe) {
                const voce = documento.createElement('li');
                voce.append(...nodiInRiga(riga.replace(/^(?:- |\d+\. )/, ''), documento));
                elenco.append(voce);
            }
            blocchi.push(elenco);
            continue;
        }
        const paragrafo = documento.createElement('p');
        paragrafo.append(...nodiInRiga(parte, documento));
        blocchi.push(paragrafo);
    }
    return blocchi;
}

/** Oltre questa misura l'HTML incollato non si analizza: si incolla il testo semplice. */
const MASSIMO_HTML_INCOLLATO = 500_000;

/** Elementi di cui non si tiene nemmeno il testo. */
const SCARTATI = new Set(['script', 'style', 'meta', 'link', 'title', 'img', 'svg', 'math', 'object', 'embed', 'iframe',
    'frame', 'noscript', 'template', 'canvas', 'audio', 'video']);
const BLOCCHI = new Set(['p', 'div', 'h1', 'h2', 'h3', 'h4', 'h5', 'h6', 'tr', 'blockquote']);

/** {@return true se il browser offre il Sanitizer HTML ({@code Element.setHTML})}. */
export function sanitizerDisponibile(documento = globalThis.document) {
    return typeof documento?.createElement?.('div')?.setHTML === 'function';
}

/** {@return il tag dell'editor che prende il posto di un elemento incollato}, o null se ne resta solo il contenuto. */
function tagAmmesso(nome, stile) {
    if (nome === 'b' || nome === 'strong' || /font-weight:\s*(bold|[6-9]00)/i.test(stile)) return 'strong';
    if (nome === 'i' || nome === 'em' || /font-style:\s*italic/i.test(stile)) return 'em';
    if (nome === 'ul' || nome === 'ol' || nome === 'li' || nome === 'br') return nome;
    return BLOCCHI.has(nome) ? 'p' : null;
}

/**
 * {@return il contenuto incollato con le sole formattazioni dell'editor}: paragrafi, a capo, grassetto, corsivo ed
 * elenchi. Colori, caratteri, dimensioni, tabelle e immagini di Word o delle email restano fuori; il testo resta.
 *
 * <p>L'HTML degli appunti passa dal Sanitizer del browser ({@code setHTML}) su un elemento staccato dalla pagina: toglie
 * sempre script, gestori {@code on*} e indirizzi {@code javascript:}, e scarta anche gli elementi di {@code SCARTATI}.
 * Da lì si copiano solo nodi di testo ed elementi nuovi dell'elenco ammesso, senza alcun attributo: nell'editor non
 * arriva mai un nodo analizzato dagli appunti. Chi chiama controlla prima {@link sanitizerDisponibile}.</p>
 */
export function pulisciIncollato(html, documento = globalThis.document) {
    const modello = documento.createElement('div');
    modello.setHTML(html, { sanitizer: { removeElements: [...SCARTATI], removeAttributes: [] } });
    const frammento = documento.createDocumentFragment();
    const copia = (nodo, destinazione) => {
        for (const figlio of nodo.childNodes ?? []) {
            if (figlio.nodeType === 3) {
                destinazione.append(documento.createTextNode(figlio.textContent));
                continue;
            }
            if (figlio.nodeType !== 1) continue;
            const nome = tag(figlio);
            if (SCARTATI.has(nome)) continue;
            const nuovo = tagAmmesso(nome, figlio.getAttribute?.('style') ?? '');
            if (!nuovo) {
                copia(figlio, destinazione);
                continue;
            }
            const elemento = documento.createElement(nuovo);
            destinazione.append(elemento);
            if (nuovo !== 'br') copia(figlio, elemento);
        }
    };
    copia(modello, frammento);
    return frammento;
}

/** {@return l'indirizzo che finisce appena prima del cursore in un nodo di testo}, o null se non c'è. */
export function indirizzoPrimaDi(testo, fine) {
    // Una sola scansione a ritroso fino al primo spazio: niente espressioni che riprovano da ogni posizione.
    let inizio = fine;
    while (inizio > 0 && !/\s/.test(testo[inizio - 1])) inizio--;
    const parola = testo.slice(inizio, fine);
    return parola && INDIRIZZO.test(parola) ? { inizio, fine, indirizzo: parola } : null;
}

/** {@return lo storage del browser}, o null se manca o se il browser ne nega l'accesso già in lettura. */
function memoriaDelBrowser() {
    try {
        return globalThis.localStorage ?? null;
    } catch {
        return null;
    }
}

/** Bozza del testo nel browser, per account: oggetto e testo, mai allegati o destinatari. */
export class BozzaComunicazione {
    #chiave;
    #memoria;

    constructor(utente, memoria = memoriaDelBrowser()) {
        this.#chiave = PREFISSO_BOZZA + (utente || 'anonimo');
        this.#memoria = memoria;
    }

    leggi() {
        try {
            const dati = JSON.parse(this.#memoria?.getItem(this.#chiave) ?? 'null');
            if (typeof dati?.contenuto !== 'string') return null;
            // Senza la data, come nelle bozze salvate da versioni precedenti, non si sa quanto è vecchia: vale scaduta.
            if (!(Date.now() - dati.salvataIl < DURATA_BOZZA)) {
                this.cancella();
                return null;
            }
            return { titolo: String(dati.titolo ?? ''), contenuto: dati.contenuto };
        } catch {
            return null;
        }
    }

    salva({ titolo, contenuto }) {
        try {
            if (!titolo.trim() && !contenuto.trim()) this.#memoria?.removeItem(this.#chiave);
            else this.#memoria?.setItem(this.#chiave, JSON.stringify({ titolo, contenuto, salvataIl: Date.now() }));
        } catch {
            // Memoria piena o negata dal browser: la bozza semplicemente non si salva.
        }
    }

    cancella() {
        try {
            this.#memoria?.removeItem(this.#chiave);
        } catch {
            // Come sopra.
        }
    }
}

/** Distanza in pixel tra il menu della selezione e il testo selezionato. */
const STACCO_BOLLA = 8;

/** {@return la selezione del documento se copre del testo nell'area}, o null. */
function selezioneNellArea(area, documento) {
    const selezione = documento.getSelection?.();
    if (!selezione || selezione.isCollapsed || !selezione.rangeCount) return null;
    return area.contains(selezione.anchorNode) && area.contains(selezione.focusNode) ? selezione : null;
}

/**
 * Il menu sopra il testo selezionato con il mouse, come nei programmi di videoscrittura: compare a selezione finita,
 * centrato sopra il testo (sotto, se sopra non c'è posto), e sparisce appena la selezione si chiude o esce dall'area.
 * I comandi sono quelli della barra, collegati con gli altri pulsanti {@code data-comando}.
 */
function collegaBolla(bolla, area, documento) {
    const base = bolla?.parentElement;
    if (!base) return;
    const nascondi = () => { bolla.hidden = true; };
    const mostra = () => {
        const selezione = selezioneNellArea(area, documento);
        if (!selezione) return nascondi();
        bolla.hidden = false;
        const testo = selezione.getRangeAt(0).getBoundingClientRect();
        const riquadro = base.getBoundingClientRect();
        const sinistra = testo.left + testo.width / 2 - riquadro.left - bolla.offsetWidth / 2;
        const sopra = testo.top - riquadro.top - bolla.offsetHeight - STACCO_BOLLA;
        bolla.style.left = `${Math.max(0, Math.min(sinistra, base.clientWidth - bolla.offsetWidth))}px`;
        bolla.style.top = `${sopra >= 0 ? sopra : testo.bottom - riquadro.top + STACCO_BOLLA}px`;
    };
    // Dopo il rilascio il browser aggiorna la selezione: si legge al giro successivo.
    const mostraDopo = () => setTimeout(mostra, 0);
    area.addEventListener('mouseup', mostraDopo);
    area.addEventListener('keyup', evento => (evento.key === 'Escape' ? nascondi() : evento.shiftKey && mostraDopo()));
    area.addEventListener('blur', nascondi);
    area.addEventListener('scroll', nascondi);
    documento.addEventListener?.('selectionchange', () => {
        if (!bolla.hidden && !selezioneNellArea(area, documento)) nascondi();
    });
    // Dopo un comando il testo può spostarsi (un elenco lo rientra): il menu lo segue.
    bolla.addEventListener('click', mostraDopo);
}

/**
 * Collega l'editor visuale al campo nascosto del testo. Ogni modifica riscrive il Markdown nel campo e lo annuncia con
 * un evento «input», così contatore, controlli e bozza restano quelli del campo. Svuotando il modulo (dopo un invio
 * riuscito) l'editor si svuota e la bozza si cancella.
 *
 * @param {HTMLElement} contenitore riquadro con [data-editor-visuale]
 * @returns {{sincronizza: () => void} | null}
 */
export function collegaEditorVisuale(contenitore, {
    documento = globalThis.document,
    bozza = new BozzaComunicazione(documento?.body?.dataset?.utente)
} = {}) {
    const campo = contenitore?.querySelector('textarea');
    const area = contenitore?.querySelector('[data-editor-area]');
    if (!campo || !area) return null;
    const form = campo.form;
    const titolo = form?.elements?.titolo;
    const barra = contenitore.querySelector('[data-editor-barra]');
    const avviso = contenitore.querySelector('[data-editor-bozza]');
    const esegui = (comando, valore = null) => documento.execCommand?.(comando, false, valore);
    esegui('defaultParagraphSeparator', 'p');
    // Il campo vero è nascosto: chi porta il fuoco sul campo (un errore del server) o preme la sua etichetta lo porta
    // sull'editor.
    campo.focus = () => area.focus();
    for (const etichetta of campo.labels ?? []) etichetta.addEventListener('click', () => area.focus());

    let attesa = null;
    const scritto = () => ({ titolo: titolo?.value ?? '', contenuto: campo.value });
    // Quello che la bozza contiene già: la scadenza riparte solo se il testo cambia davvero.
    let salvato = { titolo: '', contenuto: '' };
    const salvaBozza = () => {
        clearTimeout(attesa);
        attesa = setTimeout(() => {
            const attuale = scritto();
            if (attuale.titolo === salvato.titolo && attuale.contenuto === salvato.contenuto) return;
            salvato = attuale;
            bozza.salva(attuale);
        }, ATTESA_BOZZA);
    };
    const sincronizza = () => {
        campo.value = inMarkdown(area);
        area.classList?.toggle?.('vuoto', !area.textContent.trim() && !area.querySelector('li'));
        campo.dispatchEvent(new Event('input', { bubbles: true }));
        salvaBozza();
    };

    /** Grassetto e corsivo si vedono premuti quando il cursore sta in un testo che li ha. */
    const aggiornaBarra = () => {
        for (const pulsante of contenitore.querySelectorAll('[data-stato]')) {
            const stato = pulsante.dataset.stato;
            if (stato) pulsante.setAttribute('aria-pressed', String(Boolean(documento.queryCommandState?.(stato))));
        }
    };

    const menu = contenitore.querySelector('[data-editor-menu]');
    const apriMenu = contenitore.querySelector('[data-editor-elenco]');
    const chiudiMenu = ({ fuoco = false } = {}) => {
        if (!menu || menu.hidden) return;
        menu.hidden = true;
        apriMenu?.setAttribute('aria-expanded', 'false');
        if (fuoco) apriMenu?.focus();
    };
    // Un clic sul pulsante aperto deve chiuderlo una volta sola, senza riaprirlo dopo focusout.
    apriMenu?.addEventListener('mousedown', evento => {
        if (!menu.hidden) evento.preventDefault();
    });
    apriMenu?.addEventListener('click', () => {
        const apri = menu.hidden;
        menu.hidden = !apri;
        apriMenu.setAttribute('aria-expanded', String(apri));
        if (apri) menu.querySelector('[role="menuitem"]')?.focus();
    });
    menu?.addEventListener('focusout', evento => {
        if (!menu.contains(evento.relatedTarget)) chiudiMenu();
    });
    menu?.addEventListener('keydown', evento => {
        const voci = [...menu.querySelectorAll('[role="menuitem"]')];
        const attuale = voci.indexOf(evento.target);
        if (evento.key === 'Escape') {
            evento.preventDefault();
            chiudiMenu({ fuoco: true });
        } else if (evento.key === 'ArrowDown' || evento.key === 'ArrowUp') {
            evento.preventDefault();
            voci[(attuale + (evento.key === 'ArrowDown' ? 1 : -1) + voci.length) % voci.length]?.focus();
        }
    });
    documento.addEventListener?.('click', evento => {
        if (!menu?.hidden && !menu.contains(evento.target) && !apriMenu?.contains(evento.target)) chiudiMenu();
    });

    for (const pulsante of contenitore.querySelectorAll('[data-comando]')) {
        // Il clic non porta via il fuoco dall'editor: il comando vale sulla selezione di chi scrive.
        pulsante.addEventListener('mousedown', evento => evento.preventDefault());
        pulsante.addEventListener('click', () => {
            area.focus();
            esegui(pulsante.dataset.comando);
            chiudiMenu();
            sincronizza();
            aggiornaBarra();
        });
    }

    // Il primo testo nasce già in un paragrafo: così ogni a capo fa un paragrafo nuovo, uguale a quelli dopo.
    area.addEventListener('focus', () => {
        if (area.childNodes.length) return;
        const paragrafo = documento.createElement('p');
        paragrafo.append(documento.createElement('br'));
        area.append(paragrafo);
        documento.getSelection?.()?.collapse(paragrafo, 0);
    });
    area.addEventListener('input', sincronizza);
    area.addEventListener('keyup', aggiornaBarra);
    area.addEventListener('mouseup', aggiornaBarra);
    collegaBolla(contenitore.querySelector('[data-editor-bolla]'), area, documento);
    area.addEventListener('paste', evento => {
        const appunti = evento.clipboardData;
        if (!appunti) return;
        // L'incolla del browser non parte mai: si inserisce l'HTML pulito oppure il testo semplice.
        evento.preventDefault();
        const html = appunti.getData('text/html');
        if (html && html.length <= MASSIMO_HTML_INCOLLATO && sanitizerDisponibile(documento)) {
            const contenitoreTemporaneo = documento.createElement('div');
            contenitoreTemporaneo.append(pulisciIncollato(html, documento));
            esegui('insertHTML', contenitoreTemporaneo.innerHTML);
        } else {
            const testo = appunti.getData('text/plain');
            if (testo) esegui('insertText', testo);
        }
        sincronizza();
    });
    // Uno spazio o un a capo dopo un indirizzo lo fa diventare un link, come nei programmi di videoscrittura.
    area.addEventListener('keydown', evento => {
        if (evento.key !== ' ' && evento.key !== 'Enter') return;
        const selezione = documento.getSelection?.();
        const nodo = selezione?.anchorNode;
        if (!selezione?.isCollapsed || nodo?.nodeType !== 3 || nodo.parentElement?.closest('a')) return;
        const trovato = indirizzoPrimaDi(nodo.textContent, selezione.anchorOffset);
        if (!trovato) return;
        const intervallo = documento.createRange();
        intervallo.setStart(nodo, trovato.inizio);
        intervallo.setEnd(nodo, trovato.fine);
        const link = collegamento(documento, trovato.indirizzo);
        intervallo.surroundContents(link);
        selezione.collapse(link.nextSibling ?? link.parentNode, link.nextSibling ? 0 : link.parentNode.childNodes.length);
    });

    form?.addEventListener('reset', () => {
        clearTimeout(attesa);
        area.replaceChildren();
        area.classList?.add?.('vuoto');
        bozza.cancella();
        salvato = { titolo: '', contenuto: '' };
        if (avviso) avviso.hidden = true;
    });

    const ripresa = bozza.leggi();
    if (ripresa && (ripresa.contenuto.trim() || ripresa.titolo.trim())) {
        area.replaceChildren(...daMarkdown(ripresa.contenuto, documento));
        if (titolo && ripresa.titolo) {
            titolo.value = ripresa.titolo;
            titolo.dispatchEvent(new Event('input', { bubbles: true }));
        }
        if (avviso) {
            avviso.hidden = false;
            avviso.querySelector('[data-editor-scarta]')?.addEventListener('click', () => {
                form?.reset();
                area.focus();
            }, { once: true });
        }
    }
    campo.value = inMarkdown(area);
    area.classList?.toggle?.('vuoto', !area.textContent.trim());
    campo.dispatchEvent(new Event('input', { bubbles: true }));
    // Solo ora: gli eventi del ripristino aggiornano i contatori ma non sono modifiche di chi scrive.
    salvato = scritto();
    titolo?.addEventListener('input', salvaBozza);
    return { sincronizza };
}

