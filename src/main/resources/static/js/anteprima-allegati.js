/**
 * Anteprima degli allegati nella pagina di una comunicazione: un clic sull'allegato lo apre dentro PICUS, senza
 * scaricarlo. Le immagini si vedono intere e un clic le ingrandisce; i PDF si leggono pagina per pagina, con le
 * immagini delle pagine preparate dal server, così il browser non interpreta mai il documento; il testo si legge come
 * testo semplice. Dall'anteprima il file si scarica sempre e, con più allegati, si passa all'altro con le frecce.
 *
 * Il collegamento resta quello dello scaricamento: con il tasto centrale, Ctrl, ⌘, Maiusc o Alt fa quello che fa
 * sempre. Sul telefono l'anteprima occupa lo schermo e il tasto o il gesto «indietro» la chiude senza lasciare la
 * pagina.
 */
import { api } from './area-client.js';
import { el, elSvg } from './dom.js';

/** Caratteri di un file di testo mostrati nell'anteprima: un file più lungo si legge intero scaricandolo. */
export const TESTO_MOSTRATO = 100_000;
/** Ingrandimento massimo di un'immagine rispetto allo spazio dell'anteprima, anche se l'originale è più grande. */
const INGRANDIMENTO_MASSIMO = 2.5;
/** Segno della voce di cronologia aggiunta all'apertura, che «indietro» toglie chiudendo l'anteprima. */
const VOCE_CRONOLOGIA = 'anteprimaAllegato';

const MODI = { PNG: 'immagine', JPEG: 'immagine', PDF: 'pagine', TXT: 'testo' };

let progressivo = 0;

/** {@return indirizzo dell'allegato: lo scaricamento, e la base delle pagine di un PDF} */
export function percorsoAllegato(id) {
    return `/api/comunicazioni/allegati/${encodeURIComponent(id)}`;
}

/** {@return come si mostra un allegato del tipo dato: «immagine», «pagine» o «testo»; null se non si mostra} */
export function modoAnteprima(tipo) {
    return MODI[tipo] ?? null;
}

/** {@return i dati di un allegato scritti nel suo collegamento dalla pagina} */
export function allegatoDa(collegamento) {
    return {
        id: collegamento.dataset.anteprimaAllegato,
        nome: collegamento.getAttribute('download') ?? '',
        tipo: collegamento.dataset.allegatoTipo ?? '',
        dimensione: collegamento.dataset.allegatoDimensione ?? ''
    };
}

/** {@return la riga sotto il nome: tipo, peso e, quando si conoscono, le pagine} */
export function descrizioneAllegato({ tipo, dimensione }, pagine = 0) {
    const parti = [tipo, dimensione].filter(Boolean);
    if (pagine > 0) parti.push(pagine === 1 ? '1 pagina' : `${pagine} pagine`);
    return parti.join(' · ');
}

/**
 * Taglia un testo troppo lungo per l'anteprima alla fine di una riga, così l'ultima riga mostrata è intera.
 *
 * @returns {{testo: string, tagliato: boolean}}
 */
export function testoMostrato(testo, massimo = TESTO_MOSTRATO) {
    if (testo.length <= massimo) return { testo, tagliato: false };
    const fineRiga = testo.lastIndexOf('\n', massimo);
    return { testo: testo.slice(0, fineRiga > 0 ? fineRiga : massimo), tagliato: true };
}

/** {@return l'avviso sotto le pagine mostrate di un PDF più lungo dell'anteprima} */
export function avvisoAltrePagine(totale, mostrate) {
    return `Qui ci sono le prime ${mostrate} pagine su ${totale}: per leggere le altre scarica il file.`;
}

/** {@return se il clic apre l'anteprima: tasto principale, senza i tasti che chiedono al browser altro} */
export function clicPerAnteprima(evento) {
    return !evento.defaultPrevented && (evento.button ?? 0) === 0
        && !evento.ctrlKey && !evento.metaKey && !evento.shiftKey && !evento.altKey;
}

/**
 * Collega l'anteprima agli allegati della pagina: il Banco li vede come etichette, chi ha ricevuto la comunicazione
 * come schede. Le frecce dell'anteprima scorrono gli allegati nell'ordine della pagina.
 *
 * @param {ParentNode} [radice] dove cercare i collegamenti con {@code data-anteprima-allegato}
 * @param {object} [opzioni]
 * @param {Window} [opzioni.finestra] finestra della cronologia, per chiudere l'anteprima con «indietro»
 * @returns {number} quanti allegati si aprono in anteprima
 */
export function collegaAnteprimeAllegati(radice = document, { finestra = globalThis } = {}) {
    const collegamenti = [...radice.querySelectorAll('[data-anteprima-allegato]')]
        .filter(collegamento => modoAnteprima(collegamento.dataset.allegatoTipo));
    const allegati = collegamenti.map(allegatoDa);
    collegamenti.forEach((collegamento, indice) => collegamento.addEventListener('click', evento => {
        if (!clicPerAnteprima(evento)) return;
        evento.preventDefault();
        new VisoreAllegati(allegati, { origine: collegamento, finestra }).apri(indice);
    }));
    return collegamenti.length;
}

function icona(nome) {
    const svg = elSvg('svg', { class: 'icon', 'aria-hidden': 'true' });
    svg.append(elSvg('use', { href: '/img/icons.svg#' + nome }));
    return svg;
}

/** Pulsante tondo con solo l'icona: il nome accessibile è anche il suggerimento al passaggio del mouse. */
function pulsanteIcona(nome, etichetta, classe, azione) {
    const pulsante = el('button', null, classe);
    pulsante.type = 'button';
    pulsante.setAttribute('aria-label', etichetta);
    pulsante.title = etichetta;
    pulsante.append(icona(nome));
    pulsante.addEventListener('click', azione);
    return pulsante;
}

/**
 * Finestra dell'anteprima, nativa e modale: tastiera, Esc e fuoco li gestisce il browser, e alla chiusura il fuoco
 * torna all'allegato da cui si è partiti. Esiste solo finché è aperta.
 */
export class VisoreAllegati {
    #allegati;
    #indice = 0;
    #origine;
    #finestra;
    #dialog;
    #sigla;
    #nome;
    #descrizione;
    #scarica;
    #corpo;
    #scorri;
    #posizione;
    #precedente;
    #successivo;
    #chiudi;
    #esito;
    /** Annulla le letture dell'allegato mostrato quando si passa a un altro o si chiude. */
    #letture = null;
    /** L'apertura ha aggiunto una voce alla cronologia, ancora da togliere. */
    #inCronologia = false;
    #suIndietro = () => {
        this.#inCronologia = false;
        if (this.#dialog.open) this.#dialog.close();
    };

    /**
     * @param {Array<{id: string, nome: string, tipo: string, dimensione: string}>} allegati in ordine di pagina
     * @param {object} [opzioni]
     * @param {HTMLElement} [opzioni.origine] collegamento da cui si apre, che riceve il fuoco alla chiusura
     * @param {Window} [opzioni.finestra] finestra della cronologia
     */
    constructor(allegati, { origine = null, finestra = globalThis } = {}) {
        this.#allegati = allegati;
        this.#origine = origine;
        this.#finestra = finestra;
        const id = 'anteprima-allegato-' + (++progressivo);
        this.#dialog = el('dialog', null, 'anteprima-allegato');
        this.#dialog.setAttribute('aria-labelledby', id + '-nome');
        this.#dialog.setAttribute('aria-describedby', id + '-descrizione');

        this.#sigla = el('span', null, 'scheda-allegato-sigla anteprima-sigla');
        this.#sigla.setAttribute('aria-hidden', 'true');
        this.#nome = el('h2', null, 'anteprima-nome');
        this.#nome.id = id + '-nome';
        this.#descrizione = el('p', null, 'anteprima-descrizione');
        this.#descrizione.id = id + '-descrizione';
        const titolo = el('div', null, 'anteprima-titolo');
        titolo.append(this.#nome, this.#descrizione);
        this.#scarica = el('a', null, 'btn btn-secondary btn-sm anteprima-scarica');
        this.#scarica.append(icona('download'), el('span', 'Scarica', 'anteprima-scarica-testo'));
        this.#chiudi = pulsanteIcona('close', 'Chiudi l’anteprima', 'anteprima-chiudi', () => this.chiudi());
        this.#chiudi.autofocus = true;
        const testa = el('header', null, 'anteprima-testa');
        testa.append(this.#sigla, titolo, this.#scarica, this.#chiudi);

        this.#corpo = el('div', null, 'anteprima-corpo');
        this.#esito = el('p', null, 'sr-only');
        this.#esito.setAttribute('role', 'status');

        this.#precedente = pulsanteIcona('chevron', 'Allegato precedente', 'anteprima-freccia anteprima-precedente',
            () => this.#vai(-1));
        this.#successivo = pulsanteIcona('chevron', 'Allegato successivo', 'anteprima-freccia', () => this.#vai(1));
        this.#posizione = el('span', null, 'anteprima-posizione');
        this.#scorri = el('nav', null, 'anteprima-scorri');
        this.#scorri.setAttribute('aria-label', 'Allegati');
        this.#scorri.append(this.#precedente, this.#posizione, this.#successivo);
        this.#scorri.hidden = allegati.length < 2;

        this.#dialog.append(testa, this.#corpo, this.#scorri, this.#esito);
        this.#dialog.addEventListener('keydown', evento => this.#tasto(evento));
        // Il clic sul velo intorno alla finestra la chiude, come Esc.
        this.#dialog.addEventListener('click', evento => {
            if (evento.target === this.#dialog) this.chiudi();
        });
        this.#dialog.addEventListener('close', () => this.#chiusa(), { once: true });
    }

    /** L'elemento della finestra, per chi la osserva. */
    get dialog() {
        return this.#dialog;
    }

    /** Apre l'anteprima sull'allegato con l'indice dato. */
    apri(indice) {
        document.body.append(this.#dialog);
        this.#mostra(indice);
        this.#dialog.showModal();
        const cronologia = this.#finestra.history;
        if (cronologia?.pushState) {
            cronologia.pushState({ ...cronologia.state, [VOCE_CRONOLOGIA]: true }, '');
            this.#inCronologia = true;
            this.#finestra.addEventListener('popstate', this.#suIndietro);
        }
    }

    chiudi() {
        if (this.#dialog.open) this.#dialog.close();
    }

    /** Dopo la chiusura, comunque sia avvenuta: niente più letture, via la finestra e la sua voce di cronologia. */
    #chiusa() {
        this.#letture?.abort();
        this.#finestra.removeEventListener?.('popstate', this.#suIndietro);
        this.#dialog.remove();
        if (this.#inCronologia && this.#finestra.history?.state?.[VOCE_CRONOLOGIA]) this.#finestra.history.back();
        this.#inCronologia = false;
        // Il browser rimette il fuoco dove era; se non c'è riuscito, torna all'allegato.
        const attivo = document.activeElement;
        if (!attivo || attivo === document.body) this.#origine?.focus?.({ preventScroll: true });
    }

    /** Frecce sinistra e destra: allegato precedente e successivo, se l'immagine non è ingrandita. */
    #tasto(evento) {
        if (this.#allegati.length < 2 || evento.altKey || evento.ctrlKey || evento.metaKey) return;
        if (this.#corpo.classList.contains('ingrandita')) return;
        const passo = { ArrowLeft: -1, ArrowRight: 1 }[evento.key];
        if (!passo) return;
        evento.preventDefault();
        this.#vai(passo);
    }

    #vai(passo) {
        const indice = this.#indice + passo;
        if (indice < 0 || indice >= this.#allegati.length) return;
        const attivo = document.activeElement;
        const fuocoDentro = attivo !== this.#dialog && this.#dialog.contains(attivo);
        this.#mostra(indice);
        if (fuocoDentro) this.#mantieniFuoco(attivo, passo);
    }

    /**
     * Il comando con il fuoco può essere appena diventato inattivo, come la freccia arrivata all'ultimo allegato, o
     * sparito con il contenuto dell'allegato lasciato: il fuoco passa alla freccia che porta ancora da qualche parte,
     * così ← e → continuano a funzionare senza Tab.
     */
    #mantieniFuoco(attivo, passo) {
        if (this.#dialog.contains(attivo) && !attivo.disabled) return;
        const [avanti, indietro] = passo > 0 ? [this.#successivo, this.#precedente] : [this.#precedente, this.#successivo];
        const destinazione = [avanti, indietro].find(freccia => !freccia.disabled) ?? this.#chiudi;
        destinazione.focus();
    }

    #mostra(indice) {
        this.#letture?.abort();
        this.#letture = new AbortController();
        this.#indice = indice;
        const allegato = this.#allegati[indice];
        const modo = modoAnteprima(allegato.tipo);
        this.#sigla.textContent = allegato.tipo;
        this.#sigla.dataset.tipo = allegato.tipo;
        this.#nome.textContent = allegato.nome;
        this.#nome.title = allegato.nome;
        this.#descrizione.textContent = descrizioneAllegato(allegato);
        this.#scarica.href = percorsoAllegato(allegato.id);
        this.#scarica.setAttribute('download', allegato.nome);
        this.#scarica.setAttribute('aria-label', `Scarica ${allegato.nome}`);
        this.#posizione.textContent = `${indice + 1} di ${this.#allegati.length}`;
        this.#precedente.disabled = indice === 0;
        this.#successivo.disabled = indice === this.#allegati.length - 1;
        this.#corpo.dataset.modo = modo;
        this.#corpo.classList.remove('ingrandita');
        this.#corpo.replaceChildren();
        this.#dialog.scrollTop = 0;
        if (modo === 'immagine') this.#immagine(allegato, this.#letture.signal);
        else if (modo === 'pagine') void this.#pagine(allegato, this.#letture.signal);
        else void this.#testo(allegato, this.#letture.signal);
    }

    /** Gli ascoltatori valgono solo per questa visualizzazione: un errore tardivo non tocca l'allegato aperto dopo. */
    #immagine(allegato, signal) {
        const immagine = el('img', null, 'anteprima-immagine');
        immagine.alt = allegato.nome;
        immagine.decoding = 'async';
        const zoom = el('button', null, 'anteprima-zoom');
        zoom.type = 'button';
        // Durante il caricamento Tab resta sui comandi utilizzabili del dialogo.
        zoom.disabled = true;
        zoom.setAttribute('aria-pressed', 'false');
        zoom.setAttribute('aria-label', 'Ingrandisci l’immagine');
        zoom.append(immagine);
        immagine.addEventListener('error', () => {
            if (!signal.aborted) this.#nonDisponibile(allegato);
        }, { once: true, signal });
        // Un'immagine già mostrata alle sue dimensioni vere non ha niente da ingrandire.
        immagine.addEventListener('load', () => {
            if (signal.aborted) return;
            const ingrandibile = immagine.naturalWidth > immagine.clientWidth + 1
                || immagine.naturalHeight > immagine.clientHeight + 1;
            if (!ingrandibile) return;
            zoom.disabled = false;
            zoom.addEventListener('click', evento => this.#ingrandisci(zoom, immagine, evento), { signal });
        }, { once: true, signal });
        immagine.src = percorsoAllegato(allegato.id);
        this.#corpo.append(zoom);
    }

    /**
     * Alterna l'immagine adattata allo spazio e l'immagine ingrandita, fino alle sue dimensioni vere e non oltre
     * {@link INGRANDIMENTO_MASSIMO} volte lo spazio. Il punto cliccato resta sotto il puntatore; da tastiera si
     * ingrandisce il centro.
     */
    #ingrandisci(zoom, immagine, evento) {
        const ingrandita = zoom.getAttribute('aria-pressed') !== 'true';
        const riquadro = immagine.getBoundingClientRect();
        const daPuntatore = evento.detail > 0 && riquadro.width > 0;
        const x = daPuntatore ? (evento.clientX - riquadro.left) / riquadro.width : .5;
        const y = daPuntatore ? (evento.clientY - riquadro.top) / riquadro.height : .5;
        zoom.setAttribute('aria-pressed', String(ingrandita));
        zoom.setAttribute('aria-label', ingrandita ? 'Adatta l’immagine allo spazio' : 'Ingrandisci l’immagine');
        this.#corpo.classList.toggle('ingrandita', ingrandita);
        if (!ingrandita) {
            immagine.style.width = '';
            return;
        }
        const spazio = this.#corpo.clientWidth;
        const larghezza = Math.max(riquadro.width, Math.min(immagine.naturalWidth, spazio * INGRANDIMENTO_MASSIMO));
        immagine.style.width = `${Math.round(larghezza)}px`;
        this.#corpo.scrollLeft = x * this.#corpo.scrollWidth - this.#corpo.clientWidth / 2;
        this.#corpo.scrollTop = y * this.#corpo.scrollHeight - this.#corpo.clientHeight / 2;
    }

    async #pagine(allegato, signal) {
        const base = percorsoAllegato(allegato.id) + '/pagine';
        this.#caricamento();
        let pdf;
        try {
            pdf = await api(base, { signal });
        } catch (errore) {
            if (!signal.aborted) this.#nonDisponibile(allegato, errore);
            return;
        }
        if (signal.aborted) return;
        const { totale, pagine } = pdf;
        this.#descrizione.textContent = descrizioneAllegato(allegato, totale);
        const elenco = el('ol', null, 'anteprima-pagine');
        elenco.setAttribute('aria-label', 'Pagine');
        pagine.forEach(({ larghezza, altezza }, i) =>
            elenco.append(this.#pagina({ base, numero: i + 1, totale, larghezza, altezza }, signal)));
        this.#corpo.replaceChildren(elenco);
        if (totale > pagine.length) this.#corpo.append(this.#avviso(avvisoAltrePagine(totale, pagine.length)));
        this.#esito.textContent = descrizioneAllegato(allegato, totale);
    }

    /**
     * Una pagina del PDF: lo spazio è riservato subito, l'immagine arriva quando la pagina si avvicina. Una pagina che
     * non arriva lo dice senza spostare il fuoco di chi sta usando altri comandi; «Riprova» resta al suo posto, occupato,
     * finché la pagina non arriva o non fallisce di nuovo, così il fuoco non finisce fuori dalla finestra.
     */
    #pagina({ base, numero, totale, larghezza, altezza }, signal) {
        const voce = el('li', null, 'anteprima-pagina');
        let tentativi = 0;
        const immagineDella = () => {
            const immagine = el('img');
            immagine.alt = `Pagina ${numero} di ${totale}`;
            immagine.width = larghezza;
            immagine.height = altezza;
            immagine.decoding = 'async';
            return immagine;
        };
        const indirizzo = tentativo => `${base}/${numero}` + (tentativo ? `?tentativo=${tentativo}` : '');
        const guasta = () => {
            const ritenta = el('button', 'Riprova', 'btn btn-secondary btn-sm');
            ritenta.type = 'button';
            ritenta.addEventListener('click', () => riprova(ritenta));
            const guasto = el('div', null, 'anteprima-pagina-guasta');
            guasto.style.aspectRatio = `${larghezza} / ${altezza}`;
            guasto.append(el('p', `La pagina ${numero} non si è caricata.`), ritenta);
            voce.replaceChildren(guasto);
            this.#esito.textContent = `La pagina ${numero} non si è caricata.`;
            return ritenta;
        };
        const riprova = ritenta => {
            if (ritenta.getAttribute('aria-disabled') === 'true') return;
            ritenta.setAttribute('aria-disabled', 'true');
            ritenta.textContent = 'Caricamento…';
            const immagine = immagineDella();
            immagine.hidden = true;
            // Il fuoco si sposta solo se è ancora su «Riprova», cioè su chi ha chiesto di riprovare.
            immagine.addEventListener('load', () => {
                if (signal.aborted) return;
                const conFuoco = document.activeElement === ritenta;
                immagine.hidden = false;
                voce.replaceChildren(immagine);
                this.#esito.textContent = `Pagina ${numero} caricata.`;
                if (conFuoco) this.#scarica.focus({ preventScroll: true });
            }, { once: true, signal });
            immagine.addEventListener('error', () => {
                if (signal.aborted) return;
                const conFuoco = document.activeElement === ritenta;
                const nuovo = guasta();
                if (conFuoco) nuovo.focus({ preventScroll: true });
            }, { once: true, signal });
            immagine.src = indirizzo(++tentativi);
            voce.append(immagine);
        };
        const prima = immagineDella();
        prima.loading = 'lazy';
        prima.addEventListener('error', () => {
            if (!signal.aborted) guasta();
        }, { once: true, signal });
        prima.src = indirizzo(0);
        voce.append(prima);
        return voce;
    }

    async #testo(allegato, signal) {
        this.#caricamento();
        let contenuto;
        try {
            contenuto = await api(percorsoAllegato(allegato.id), { signal, decodificaJson: testo => testo });
        } catch (errore) {
            if (!signal.aborted) this.#nonDisponibile(allegato, errore);
            return;
        }
        if (signal.aborted) return;
        const { testo, tagliato } = testoMostrato(contenuto);
        this.#corpo.replaceChildren(el('pre', testo, 'anteprima-testo'));
        if (tagliato) this.#corpo.append(this.#avviso('Qui c’è l’inizio del file: per leggerlo tutto scaricalo.'));
        this.#esito.textContent = '';
    }

    #caricamento() {
        this.#corpo.replaceChildren(el('p', 'Caricamento dell’anteprima…', 'anteprima-stato'));
        this.#esito.textContent = 'Caricamento dell’anteprima…';
    }

    #avviso(testo) {
        return el('p', testo, 'anteprima-avviso');
    }

    /** L'anteprima non si è caricata: lo si dice, con il messaggio del server se c'è, e si offre lo scaricamento. */
    #nonDisponibile(allegato, errore) {
        const scarica = el('a', null, 'btn btn-primary');
        scarica.href = percorsoAllegato(allegato.id);
        scarica.setAttribute('download', allegato.nome);
        scarica.append(icona('download'), el('span', 'Scarica il file'));
        const messaggio = errore?.stato === 503 && errore.messaggioServer
            ? errore.messaggioServer : 'Non riusciamo a mostrare l’anteprima di questo file. Puoi scaricarlo.';
        const riquadro = el('div', null, 'anteprima-guasta');
        riquadro.append(el('p', messaggio), scarica);
        // Chi aveva il fuoco sull'immagine lo ritrova sullo scaricamento che ne prende il posto.
        const conFuoco = this.#corpo.contains(document.activeElement);
        this.#corpo.replaceChildren(riquadro);
        this.#esito.textContent = messaggio;
        if (conFuoco) scarica.focus({ preventScroll: true });
    }
}
