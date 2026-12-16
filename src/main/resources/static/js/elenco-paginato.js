import { api } from './area-client.js';
import { LetturaRecente } from './lettura-recente.js';
import { leggiStato, salvaStato } from './list-state.js';
import { el, pulsante } from './dom.js';
import { azioneInCorso, chiaveRiga, focusNelleRighe, ripristinaFocusRighe } from './focus-righe.js';
import { messaggioErrore } from './esiti-form.js';

/** Elementi per pagina chiesti da chi legge un elenco intero, il massimo che il server accetta. */
export const DIMENSIONE_MASSIMA = 100;
const ATTESA_RICERCA_MS = 300;
/** Con pochi elementi e nessun filtro attivo ricerca e filtri sono rumore, come nelle liste lette in una volta. */
const SOGLIA_STRUMENTI = 5;
/** Limite di sicurezza per chi legge tutte le pagine: 200 pagine da 100 elementi. */
const PAGINE_MASSIME = 200;
const DATA = /^\d{4}-\d{2}-\d{2}$/;
/** Mentre un'azione di una riga è in corso la rilettura automatica riprova dopo questa attesa. */
export const ATTESA_AZIONE_MS = 1_000;

function opzione(testo, valore) {
    const nodo = el('option', testo);
    nodo.value = valore;
    return nodo;
}

/**
 * Filtro mostrato come fila di pillole, una sola premuta: la prima, «Tutti», vale nessun filtro. Come un select espone
 * {@code value}, così l'elenco lo legge, lo salva e lo azzera allo stesso modo; accanto a ogni voce può mostrare un
 * conteggio.
 */
class FiltroPillole {

    constructor(etichetta, alCambio) {
        this.gruppo = el('div', null, 'list-pills');
        this.gruppo.setAttribute('role', 'group');
        this.gruppo.setAttribute('aria-label', etichetta);
        this.alCambio = alCambio;
        this.valore = '';
        /** Pulsante e nodo del conteggio di ogni voce, per valore. */
        this.voci = new Map();
    }

    get value() {
        return this.valore;
    }

    set value(valore) {
        this.valore = valore;
        for (const [chiave, { pulsante }] of this.voci) pulsante.setAttribute('aria-pressed', String(chiave === valore));
    }

    /** Sostituisce le voci, con «Tutti» per prima, tenendo premuta quella attuale se c'è ancora. */
    sostituisciVoci(voci, tutti) {
        this.voci.clear();
        this.gruppo.replaceChildren(...[['', tutti], ...voci].map(([valore, testo]) => {
            const chiave = String(valore);
            const pulsante = el('button', null, 'list-pill');
            const numero = el('b');
            pulsante.type = 'button';
            pulsante.append(el('span', testo), numero);
            pulsante.addEventListener('click', () => {
                if (chiave === this.valore) return;
                this.value = chiave;
                this.alCambio();
            });
            this.voci.set(chiave, { pulsante, numero });
            return pulsante;
        }));
        this.value = this.valore;
    }

    /** Scrive accanto a ogni voce il suo conteggio; una voce senza conteggio resta senza numero. */
    conteggi(conteggi) {
        for (const [chiave, { numero }] of this.voci) {
            const valore = conteggi?.[chiave];
            numero.textContent = valore != null && valore !== '' && Number.isFinite(Number(valore)) ? String(valore) : '';
        }
    }
}

/**
 * Un elenco letto per intero non ha raggiunto il totale del server: una pagina senza elementi o senza totale, un
 * elenco cambiato durante la lettura (totale diverso, pagine sovrapposte) o più lungo del limite. Chi lo usa non deve
 * trattarlo come completo.
 */
export class ElencoIncompleto extends Error {
    constructor() {
        super('Non è stato possibile leggere l’elenco completo. Riprova tra poco.');
        this.name = 'ElencoIncompleto';
    }
}

/**
 * Legge tutte le pagine di un elenco paginato, per chi lo usa come rubrica e non lo mostra: per esempio i nomi degli
 * account o le schede di un trimestre.
 *
 * Le pagine arrivano in richieste separate: se l'elenco cambia nel frattempo, il totale non è più quello della prima
 * pagina oppure gli elementi scorrono e una pagina ripete elementi già letti. In entrambi i casi la lettura si
 * interrompe con {@link ElencoIncompleto}, che chi la usa mostra con la possibilità di riprovare.
 *
 * @param {string} indirizzo percorso dell'elenco, senza parametri
 * @param {Record<string, string>} [parametri] parametri fissi della ricerca
 * @param {(url: string) => Promise<any>} [leggi] funzione che legge una pagina
 * @returns {Promise<any[]>} elementi di tutte le pagine, nell'ordine del server
 * @throws {ElencoIncompleto} se la risposta non ha la forma di una pagina, se il totale cambia, se un elemento torna
 *     due volte (gli oggetti si riconoscono dal campo {@code id}) o se gli elementi letti non arrivano al totale
 */
export async function leggiTutteLePagine(indirizzo, parametri = {}, leggi = api) {
    const elementi = [];
    const letti = new Set();
    let totaleIniziale;
    for (let pagina = 0; pagina < PAGINE_MASSIME; pagina++) {
        const query = new URLSearchParams({ ...parametri, pagina: String(pagina), dimensione: String(DIMENSIONE_MASSIMA) });
        const risposta = await leggi(indirizzo + '?' + query);
        const totale = risposta?.totale;
        if (!Array.isArray(risposta?.elementi) || !Number.isInteger(totale) || totale < 0) throw new ElencoIncompleto();
        totaleIniziale ??= totale;
        if (totale !== totaleIniziale) throw new ElencoIncompleto();
        for (const elemento of risposta.elementi) {
            const chiave = identita(elemento);
            if (letti.has(chiave)) throw new ElencoIncompleto();
            letti.add(chiave);
            elementi.push(elemento);
        }
        if (elementi.length > totale) throw new ElencoIncompleto();
        if (elementi.length === totale) return elementi;
        if (risposta.elementi.length < DIMENSIONE_MASSIMA) throw new ElencoIncompleto();
    }
    throw new ElencoIncompleto();
}

/** Identità di un elemento letto: il campo {@code id} per gli oggetti, il valore stesso per gli altri. */
function identita(elemento) {
    return elemento !== null && typeof elemento === 'object' ? elemento.id : elemento;
}

/**
 * Elenco chiesto al server una pagina alla volta: ricerca, filtri, ordine e numero della pagina diventano parametri
 * della richiesta, così valgono su tutto l'elenco e il browser riceve solo la pagina mostrata. Usa le stesse classi
 * grafiche delle liste lette in una volta.
 *
 * La funzione {@code leggi} riceve i parametri e restituisce {@code { righe, pagina, dimensione, totale }}, con le
 * righe già pronte da mostrare; come secondo argomento riceve {@code { automatica, signal }}, da passare alle chiamate
 * all'API: {@code automatica} marca le riletture che la pagina fa da sola (#441), {@code signal} annulla la lettura
 * quando un'altra più recente prende il suo posto. Con {@code periodo} l'elenco aggiunge le date «Dal» e
 * «Al», inviate come {@code dal} e {@code al} nella forma {@code 2026-03-14}. La funzione facoltativa
 * {@code primaDiMostrare} riceve la stessa pagina solo quando viene davvero mostrata, con le stesse opzioni della
 * lettura: una risposta arrivata dopo una richiesta più recente si scarta senza chiamarla.
 *
 * Un filtro con {@code pillole: true} si mostra come fila di pulsanti sotto la ricerca invece che come select; i
 * conteggi delle sue voci si scrivono con {@link ElencoPaginato#conteggiFiltro}. La funzione facoltativa
 * {@code chiave} riconosce una riga tra due letture, per riportarci il focus dopo {@link ElencoPaginato#aggiorna}.
 * Con pochi elementi e nessun filtro ricerca e filtri si nascondono; {@code sogliaStrumenti} dice quanti (0: sempre
 * in vista).
 */
export class ElencoPaginato {

    constructor(contenitore, {
        leggi, cercaEtichetta = 'Cerca nell’elenco', segnaposto = 'Nome o parola chiave', filtri = [], ordine = null,
        colonne = [], nomi = ['risultato', 'risultati'], vuoto = 'Nessun elemento disponibile.', chiaveStato = null,
        primaDiMostrare = null, periodo = false, chiave = chiaveRiga, sogliaStrumenti = SOGLIA_STRUMENTI
    }) {
        this.contenitore = contenitore;
        this.chiave = chiave;
        this.leggi = leggi;
        this.primaDiMostrare = primaDiMostrare;
        this.nomi = nomi;
        this.testoVuoto = vuoto;
        this.chiaveStato = chiaveStato;
        this.sogliaStrumenti = sogliaStrumenti;
        this.pagina = 0;
        this.letture = new LetturaRecente();
        this.costruisci({ cercaEtichetta, segnaposto, filtri, ordine, colonne, periodo });
        this.ripristina();
        this.segnaOrdine();
    }

    costruisci({ cercaEtichetta, segnaposto, filtri, ordine, colonne, periodo }) {
        this.strumenti = el('div', null, 'list-tools');
        const ricerca = el('label', null, 'list-search campo');
        this.ricerca = el('input', null, 'form-control');
        this.ricerca.type = 'search';
        this.ricerca.autocomplete = 'off';
        this.ricerca.maxLength = 100;
        this.ricerca.placeholder = segnaposto;
        if (this.contenitore.id) this.ricerca.id = this.contenitore.id + '-search';
        ricerca.append(el('span', cercaEtichetta, 'sr-only'), this.ricerca);
        const scatolaFiltri = el('div', null, 'list-filters');
        this.filtri = new Map();
        /** Valori che ogni scelta ammette: si ripristina solo un valore ancora presente. */
        this.ammessi = new Map();
        const pillole = [];
        for (const { chiave, etichetta, voci = [], pillole: comePillole = false } of filtri) {
            if (comePillole) {
                const scelta = new FiltroPillole(etichetta, () => this.vaiA(0));
                pillole.push(scelta.gruppo);
                this.filtri.set(chiave, scelta);
                this.vociFiltro(chiave, voci);
                continue;
            }
            const contenitore = el('label', null, 'campo');
            const scelta = el('select', null, 'form-control');
            scelta.dataset.filter = chiave;
            contenitore.append(el('span', etichetta), scelta);
            scatolaFiltri.append(contenitore);
            this.filtri.set(chiave, scelta);
            this.vociFiltro(chiave, voci);
            scelta.addEventListener('change', () => this.vaiA(0));
        }
        this.costruisciOrdine(ordine, scatolaFiltri);
        /** Date del periodo per parametro: «dal» e «al», primo e ultimo giorno compresi. */
        this.date = new Map();
        if (periodo) {
            for (const [chiave, etichetta] of [['dal', 'Dal'], ['al', 'Al']]) {
                scatolaFiltri.append(this.campoData(chiave, etichetta));
            }
        }
        scatolaFiltri.hidden = !scatolaFiltri.children.length;
        this.azzera = pulsante('Cancella filtri', () => this.cancellaFiltri());
        this.azzera.classList.add('btn-quiet');
        this.strumenti.append(ricerca, scatolaFiltri, this.azzera, ...pillole);

        this.riepilogo = el('p', null, 'list-summary sr-only');
        this.riepilogo.setAttribute('role', 'status');
        this.riepilogo.setAttribute('aria-live', 'polite');
        this.stato = el('div', null, 'list-state');
        this.stato.append(this.riepilogo);
        this.conteggio = this.contenitore.id && document.querySelector?.(`[data-conteggio="${this.contenitore.id}"]`);
        this.colonne = el('div', null, 'list-columns');
        this.colonne.setAttribute('aria-hidden', 'true');
        this.colonne.append(...colonne.map(testo => el('span', testo)));
        this.colonne.hidden = !colonne.length;
        this.voci = el('div', null, 'list-items');
        this.voci.setAttribute('role', 'list');
        this.vuoto = el('p', null, 'picus-empty');
        this.vuoto.hidden = true;
        this.problema = el('div', null, 'list-problem');
        this.problema.hidden = true;
        this.pagine = el('div', null, 'list-pagination');
        this.precedente = pulsante('Precedente', () => this.vaiA(this.pagina - 1, true));
        this.successiva = pulsante('Successiva', () => this.vaiA(this.pagina + 1, true));
        this.etichettaPagina = el('span', null, 'picus-meta');
        const bottoni = el('div', null, 'page-buttons');
        bottoni.append(this.precedente, this.etichettaPagina, this.successiva);
        this.pagine.append(bottoni);
        this.pagine.hidden = true;

        this.ricerca.addEventListener('input', () => {
            clearTimeout(this.attesaRicerca);
            this.attesaRicerca = setTimeout(() => this.vaiA(0), ATTESA_RICERCA_MS);
        });
        this.ricerca.addEventListener('keydown', evento => {
            if (evento.key === 'Enter') evento.preventDefault();
        });

        this.contenitore.removeAttribute('aria-live');
        this.contenitore.classList.add('list-view');
        this.contenitore.replaceChildren(this.strumenti, this.stato, this.colonne, this.voci, this.vuoto, this.problema,
            this.pagine);
    }

    /**
     * Crea la scelta dell'ordine: un menu tra i filtri oppure, se la pagina ha un posto {@code data-ordine} con l'id del
     * contenitore (per esempio nella testata della vista), pulsanti affiancati in quel posto. In quel caso il menu resta
     * fuori dal documento e conserva il valore, così parametri e stato salvato non cambiano.
     */
    costruisciOrdine(ordine, scatolaFiltri) {
        this.ordine = null;
        this.segmentiOrdine = null;
        if (!ordine) return;
        this.ordine = el('select', null, 'form-control');
        this.ordine.replaceChildren(...ordine.voci.map(([valore, testo]) => opzione(testo, valore)));
        this.ordine.value = ordine.iniziale;
        this.ammessi.set(this.ordine, new Set(ordine.voci.map(([valore]) => valore)));
        this.ordine.addEventListener('change', () => this.vaiA(0));
        const posto = this.contenitore.id && document.querySelector?.(`[data-ordine="${this.contenitore.id}"]`);
        if (posto) {
            this.segmentiOrdine = this.segmenti(ordine.voci);
            posto.prepend(this.segmentiOrdine);
            return;
        }
        const contenitore = el('label', null, 'campo list-sort');
        contenitore.append(el('span', 'Ordina per'), this.ordine);
        scatolaFiltri.append(contenitore);
    }

    /** Un pulsante per ogni ordine: quello in uso risulta premuto, gli altri lo sostituiscono e tornano alla prima pagina. */
    segmenti(voci) {
        const gruppo = el('div', null, 'segmenti');
        gruppo.setAttribute('role', 'group');
        gruppo.setAttribute('aria-label', 'Ordina');
        gruppo.append(...voci.map(([valore, testo]) => {
            const voce = el('button', testo);
            voce.type = 'button';
            voce.value = valore;
            voce.addEventListener('click', () => this.ordina(valore));
            return voce;
        }));
        return gruppo;
    }

    async ordina(valore) {
        if (this.ordine.value === valore) return;
        this.ordine.value = valore;
        this.segnaOrdine();
        await this.vaiA(0);
    }

    segnaOrdine() {
        for (const voce of this.segmentiOrdine?.children ?? []) {
            voce.setAttribute('aria-pressed', String(voce.value === this.ordine.value));
        }
    }

    campoData(chiave, etichetta) {
        const contenitore = el('label', null, 'campo');
        const data = el('input', null, 'form-control');
        data.type = 'date';
        data.dataset.filter = chiave;
        contenitore.append(el('span', etichetta), data);
        this.date.set(chiave, data);
        data.addEventListener('change', () => {
            this.limitaPeriodo();
            return this.vaiA(0);
        });
        return contenitore;
    }

    /** Il calendario di ciascuna data non propone giorni che renderebbero il periodo vuoto. */
    limitaPeriodo() {
        const dal = this.date.get('dal');
        const al = this.date.get('al');
        if (!dal || !al) return;
        dal.max = al.value;
        al.min = dal.value;
    }

    /** Sostituisce le scelte di un filtro, per esempio gli anni letti con la pagina, mantenendo quella attuale. */
    vociFiltro(chiave, voci, tutti = 'Tutti') {
        const scelta = this.filtri.get(chiave);
        if (!scelta) return;
        const attuale = scelta.value;
        const ammessi = new Set(['', ...voci.map(([valore]) => String(valore))]);
        this.ammessi.set(scelta, ammessi);
        if (scelta instanceof FiltroPillole) scelta.sostituisciVoci(voci, tutti);
        else scelta.replaceChildren(opzione(tutti, ''), ...voci.map(([valore, testo]) => opzione(testo, String(valore))));
        scelta.value = ammessi.has(attuale) ? attuale : '';
    }

    /**
     * Scrive i conteggi accanto alle voci di un filtro a pillole; per gli altri filtri non fa nulla.
     *
     * @param {string} chiave filtro da aggiornare
     * @param {Record<string, number | string>} conteggi numero per valore della voce, con {@code ''} per «Tutti»
     */
    conteggiFiltro(chiave, conteggi) {
        const scelta = this.filtri.get(chiave);
        if (scelta instanceof FiltroPillole) scelta.conteggi(conteggi);
    }

    ammette(scelta, valore) {
        return typeof valore === 'string' && Boolean(this.ammessi.get(scelta)?.has(valore));
    }

    ripristina() {
        const salvato = leggiStato(this.chiaveStato);
        if (!salvato) return;
        this.ricerca.value = typeof salvato.testo === 'string' ? salvato.testo : '';
        for (const [chiave, scelta] of this.filtri) {
            const valore = salvato.filtri?.[chiave];
            if (this.ammette(scelta, valore)) scelta.value = valore;
        }
        if (this.ordine && this.ammette(this.ordine, salvato.ordine)) this.ordine.value = salvato.ordine;
        for (const [chiave, data] of this.date) {
            const valore = salvato.date?.[chiave];
            if (typeof valore === 'string' && DATA.test(valore)) data.value = valore;
        }
        this.limitaPeriodo();
        this.pagina = Math.max(0, Number(salvato.pagina) || 0);
    }

    salva() {
        salvaStato(this.chiaveStato, {
            testo: this.ricerca.value, pagina: this.pagina, ordine: this.ordine?.value,
            filtri: Object.fromEntries([...this.filtri].map(([chiave, scelta]) => [chiave, scelta.value])),
            date: Object.fromEntries([...this.date].map(([chiave, data]) => [chiave, data.value]))
        });
    }

    get filtrato() {
        return Boolean(this.ricerca.value.trim()) || [...this.filtri.values()].some(scelta => scelta.value)
            || [...this.date.values()].some(data => data.value);
    }

    parametri() {
        const parametri = new URLSearchParams({ pagina: String(this.pagina) });
        const testo = this.ricerca.value.trim();
        if (testo) parametri.set('testo', testo);
        for (const [chiave, scelta] of this.filtri) {
            if (scelta.value) parametri.set(chiave, scelta.value);
        }
        for (const [chiave, data] of this.date) {
            if (data.value) parametri.set(chiave, data.value);
        }
        if (this.ordine) parametri.set('ordine', this.ordine.value);
        return parametri;
    }

    vaiA(pagina, fuocoRiepilogo = false, opzioni = {}) {
        // La scelta esplicita usa già il testo corrente e supera la ricerca differita.
        clearTimeout(this.attesaRicerca);
        this.pagina = Math.max(0, pagina);
        return this.carica(fuocoRiepilogo, opzioni);
    }

    cancellaFiltri() {
        this.ricerca.value = '';
        for (const scelta of this.filtri.values()) scelta.value = '';
        for (const data of this.date.values()) data.value = '';
        this.limitaPeriodo();
        this.ricerca.focus();
        return this.vaiA(0);
    }

    /**
     * Chiede la pagina corrente; se nel frattempo è partita un'altra richiesta, questa si annulla e la sua risposta, o
     * il suo errore, si scarta. Una rilettura non riuscita lascia l'elenco com'è e rilancia l'errore. {@code automatica}
     * arriva a {@code leggi} e a {@code primaDiMostrare}: la lettura è una di quelle che la pagina fa da sola (#441).
     * {@code primaDelRidisegno} si chiama quando la risposta è arrivata, subito prima di mostrarla. Con
     * {@code rilancia} l'errore, dopo essere stato mostrato, torna a chi chiama: gli aggiornamenti automatici ripetono
     * così la lettura al ritorno sulla scheda.
     */
    async carica(fuocoRiepilogo = false,
        { rilettura = false, automatica = false, rilancia = false, primaDelRidisegno = null } = {}) {
        const lettura = this.letture.avvia();
        this.contenitore.setAttribute('aria-busy', 'true');
        try {
            const risposta = await this.leggi(this.parametri(), { automatica, signal: lettura.signal });
            if (!lettura.attuale()) return;
            primaDelRidisegno?.();
            this.mostra(risposta, fuocoRiepilogo, { automatica });
        } catch (causa) {
            if (lettura.attuale()) this.nonRiuscita(causa, { rilettura, rilancia });
        } finally {
            if (lettura.attuale()) this.contenitore.setAttribute('aria-busy', 'false');
        }
    }

    /** Una rilettura lascia l'elenco com'è, le altre letture mostrano il problema; l'errore torna se richiesto. */
    nonRiuscita(causa, { rilettura, rilancia }) {
        if (!rilettura) this.mostraProblema(causa);
        if (rilettura || rilancia) throw causa;
    }

    /**
     * Rilettura automatica della pagina mostrata, con gli stessi filtri (#441). Chi legge non si sposta: il focus su
     * una riga torna sulla stessa riga, riconosciuta dalla sua chiave, e sullo stesso controllo; se la riga non
     * c'è più va al riepilogo. Se la lettura non riesce l'elenco resta com'è. Mentre un'azione di una riga è in corso,
     * con il suo pulsante disattivato, la rilettura aspetta che finisca: l'azione può aprire una conferma e riportare
     * poi il focus sul pulsante.
     *
     * @param {{automatica?: boolean}} [occasione] quella degli aggiornamenti automatici: con {@code automatica} la
     *     lettura non conta come attività dell'utente
     */
    async aggiorna({ automatica = false } = {}) {
        clearTimeout(this.attesaAzione);
        if (azioneInCorso(this.voci)) {
            this.attesaAzione = setTimeout(() => {
                void this.aggiorna({ automatica });
            }, ATTESA_AZIONE_MS);
            return;
        }
        // Il focus si legge subito prima di ridisegnare: nell'attesa chi usa la pagina può aver scelto un'altra riga.
        let focus = null;
        const primaDelRidisegno = () => { focus = focusNelleRighe(this.voci, this.chiave); };
        await this.carica(false, { rilettura: true, automatica, primaDelRidisegno });
        if (ripristinaFocusRighe(this.voci, focus, this.chiave)) return;
        const riepilogo = this.riepilogo.textContent ? this.riepilogo : this.vuoto;
        riepilogo.tabIndex = -1;
        riepilogo.focus({ preventScroll: true });
    }

    /** Mostra una pagina già letta, per esempio quella scritta nel documento dal server. */
    mostra(letta, fuocoRiepilogo = false, { automatica = false } = {}) {
        const { righe, pagina, dimensione, totale } = letta;
        const pagineTotali = Math.max(1, Math.ceil(totale / dimensione));
        // Se la pagina chiesta non esiste più (per esempio dopo una revoca o un filtro), si torna all'ultima.
        if (!righe.length && totale > 0 && pagina >= pagineTotali) {
            void this.vaiA(pagineTotali - 1, false, { automatica });
            return;
        }
        this.primaDiMostrare?.(letta, { automatica });
        this.pagina = pagina;
        for (const riga of righe) riga.setAttribute('role', 'listitem');
        this.voci.replaceChildren(...righe);
        this.problema.hidden = true;
        this.problema.replaceChildren();
        const filtrato = this.filtrato;
        const [singolare, plurale] = this.nomi;
        const conteggio = `${totale} ${totale === 1 ? singolare : plurale}`;
        const primo = pagina * dimensione + 1;
        this.riepilogo.textContent = totale
            ? (pagineTotali > 1 ? `${primo}–${primo + righe.length - 1} di ${conteggio}` : conteggio)
            : '';
        if (this.conteggio) this.conteggio.textContent = String(totale);
        this.strumenti.hidden = !filtrato && totale <= this.sogliaStrumenti;
        // Con meno di due elementi non c'è nulla da ordinare.
        if (this.segmentiOrdine) this.segmentiOrdine.hidden = totale < 2;
        this.segnaOrdine();
        this.stato.hidden = !totale;
        this.voci.hidden = !totale;
        this.colonne.hidden = !totale || !this.colonne.children.length;
        this.vuoto.textContent = filtrato ? 'Nessun risultato con questi filtri.' : this.testoVuoto;
        this.vuoto.hidden = totale > 0;
        this.azzera.hidden = !filtrato;
        this.precedente.disabled = pagina === 0;
        this.successiva.disabled = pagina + 1 >= pagineTotali;
        this.etichettaPagina.textContent = `Pagina ${pagina + 1} di ${pagineTotali}`;
        this.pagine.hidden = pagineTotali === 1;
        this.salva();
        if (fuocoRiepilogo) {
            this.riepilogo.tabIndex = -1;
            this.riepilogo.focus({ preventScroll: true });
        }
    }

    mostraProblema(causa) {
        const messaggio = el('p', messaggioErrore(causa, { rete: 'Riprova a caricare l’elenco.' }), 'picus-esito picus-errore');
        messaggio.setAttribute('role', 'alert');
        const riprova = pulsante('Riprova', () => this.carica());
        this.problema.replaceChildren(messaggio, riprova);
        if (causa?.stato === 401) {
            const accedi = el('a', 'Accedi di nuovo', 'btn btn-secondary btn-sm');
            accedi.href = '/login';
            this.problema.append(accedi);
        }
        this.problema.hidden = false;
        this.voci.replaceChildren();
        this.voci.hidden = true;
        this.colonne.hidden = true;
        this.riepilogo.textContent = '';
        this.vuoto.hidden = true;
        this.pagine.hidden = true;
    }
}
