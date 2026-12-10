import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { mostraContatoreVoce } from './contatori.js';
import { el } from './dom.js';
import { ElencoPaginato } from './elenco-paginato.js';
import { formattaDataOra } from './formato-data.js';
import {
    appuntamentoPannello, datiPannello, esitoPannello, fattiPannello, icona, rigaCompatta, sezionePannello, tappePannello
} from './pannello-contenuti.js';
import { PannelloLaterale } from './pannello-laterale.js';
import { registraErrore } from './registro-errori.js';
import { linkRichiesta } from './richieste-area.js';

/**
 * Avvisi di annullamento del Banco, delle OPT e degli operatori: elenco di righe compatte chiesto al server una pagina
 * alla volta, con ricerca, filtri a pillole e conteggi. Una riga apre il riepilogo dell'annullamento nel pannello
 * laterale e segna l'avviso come letto, la stessa lettura del centro notifiche.
 */
export const API_ANNULLAMENTI = '/api/avvisi/annullamenti';
/** Evento che il centro notifiche ascolta per rileggere il contatore della campanella. */
export const NOTIFICHE_LETTE = 'notifiche:lette';

const DESTINATARI = Object.freeze({ PERSONA: 'Persona', NUCLEO: 'Nucleo familiare' });
const AUTORI = Object.freeze({
    BANCO: 'dal Banco', OPT_RICHIEDENTE: 'dall’OPT', EROGATORE: 'dall’erogatore', AUTOMATICO: 'automaticamente'
});
/** Tappe della pratica prima dell'esito, nell'ordine: l'annullamento chiude l'ultima raggiunta. */
const TAPPE = Object.freeze([
    ['CREATA', 'Creata'], ['PRESA_IN_CARICO', 'Presa in carico'], ['IN_PROGRAMMAZIONE', 'In programmazione'],
    ['CONFERMATA', 'Confermata']
]);

const formato = opzioni => new Intl.DateTimeFormat('it-IT', { timeZone: 'Europe/Rome', ...opzioni });
const GIORNO = formato({ day: 'numeric', month: 'short' });
const GIORNO_ANNO = formato({ day: 'numeric', month: 'short', year: 'numeric' });
const GIORNO_ORA = formato({ day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' });
const ORA = formato({ hour: '2-digit', minute: '2-digit' });
const PER_ESTESO = formato({ weekday: 'long', day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' });
const NUMERO_GIORNO = formato({ day: 'numeric' });
const ANNO = formato({ year: 'numeric' });

/** Nell'anno in corso la data non ripete l'anno: «22 nov»; prima lo dice, «22 nov 2025». */
function giorno(istante, adesso) {
    const data = new Date(istante);
    return (ANNO.format(data) === ANNO.format(adesso) ? GIORNO : GIORNO_ANNO).format(data);
}

function quando(istante, adesso) {
    const data = new Date(istante);
    const nodo = el('time', ANNO.format(data) === ANNO.format(adesso) ? GIORNO_ORA.format(data) : formattaDataOra(istante));
    nodo.dateTime = istante;
    return nodo;
}

/** Fase della riga: l'appuntamento perso conta più della data d'invio e resta visibile anche sul telefono. */
function fase(avviso, adesso) {
    if (avviso.appuntamentoIl) {
        const testo = el('span', null, 'riga-perso');
        testo.append(icona('clock'), el('span', 'Appuntamento del ' + giorno(avviso.appuntamentoIl, adesso) + ' perso'));
        return { fase: testo, rilievo: true };
    }
    return { fase: avviso.inviataIl ? 'Inviata il ' + giorno(avviso.inviataIl, adesso) : null, rilievo: false };
}

/**
 * Riga compatta di un avviso: misura, comune e destinatario, fase e ora dell'avviso; il pallino segna quelli da leggere.
 *
 * @param {object} avviso riga di {@code GET /api/avvisi/annullamenti}
 * @param {(pulsante: HTMLButtonElement) => void} apri chiamata al clic
 * @param {Date} [adesso] istante di riferimento per decidere se mostrare l'anno
 */
export function rigaAvviso(avviso, apri, adesso = new Date()) {
    const daLeggere = !avviso.lettaIl;
    const voce = rigaCompatta({
        titolo: avviso.nomeMisura || 'Richiesta annullata',
        sotto: [avviso.comune, DESTINATARI[avviso.destinatario]].filter(Boolean).join(' · '),
        ...fase(avviso, adesso),
        quando: quando(avviso.registratoIl, adesso),
        punto: daLeggere ? 'nuovo' : undefined,
        descrizione: daLeggere ? 'Da leggere.' : undefined,
        apri
    });
    voce.dataset.avviso = avviso.id;
    return voce;
}

/** La riga diventa letta senza ricaricare l'elenco: via pallino, grassetto e testo per i lettori di schermo. */
function segnaRigaLetta(voce) {
    const pulsante = voce?.querySelector('.riga-compatta-apri');
    if (!pulsante) return;
    pulsante.classList.remove('riga-evidente');
    const pallino = pulsante.querySelector('.riga-punto');
    if (pallino) delete pallino.dataset.punto;
    pulsante.querySelector('.riga-testo .sr-only')?.remove();
}

function titoloEsito({ autore, annullataIl }) {
    const chi = AUTORI[autore];
    const data = annullataIl ? new Date(annullataIl) : null;
    const quandoEra = data ? ' il ' + GIORNO.format(data) + ' alle ' + ORA.format(data) : '';
    return 'Annullata' + (chi ? ' ' + chi : '') + quandoEra;
}

function destinatario({ tipoDestinatario, personeNucleo }) {
    const testo = DESTINATARI[tipoDestinatario];
    if (tipoDestinatario !== 'NUCLEO' || !personeNucleo) return testo;
    return testo + ', ' + personeNucleo + (personeNucleo === 1 ? ' persona' : ' persone');
}

/**
 * Corpo del pannello per una richiesta annullata: fatti, esito con il motivo, tappe raggiunte, appuntamento che non
 * vale più e dati d'invio. I dati riservati (motivo, OPT richiedente) arrivano solo a chi può vederli.
 *
 * @param {object} riepilogo risposta di {@code GET /api/richieste/{id}/annullamento}
 * @returns {Node[]} blocchi del pannello
 */
export function corpoAnnullamento(riepilogo) {
    const corpo = [
        fattiPannello([['pin', riepilogo.comune], ['building', riepilogo.optRichiedente], ['people', destinatario(riepilogo)]]),
        esitoPannello({ tono: 'no', titolo: titoloEsito(riepilogo), testo: riepilogo.motivo && '«' + riepilogo.motivo + '»' })
    ];
    const raggiunte = TAPPE.findIndex(([stato]) => stato === riepilogo.statoPrimaAnnullamento) + 1;
    if (raggiunte) {
        const tappe = TAPPE.slice(0, raggiunte).map(([, nome]) => nome);
        corpo.push(sezionePannello('Era arrivata a'), tappePannello(tappe, raggiunte, 'Annullata'));
    }
    const { appuntamento } = riepilogo;
    if (appuntamento?.dataOra) {
        const data = new Date(appuntamento.dataOra);
        corpo.push(sezionePannello('Appuntamento che non vale più'), appuntamentoPannello({
            giorno: NUMERO_GIORNO.format(data), quando: PER_ESTESO.format(data),
            dove: appuntamento.luogo || (appuntamento.aDistanza ? 'A distanza' : null), valido: false
        }));
    }
    corpo.push(datiPannello([
        ['Inviata', riepilogo.inviataIl && formattaDataOra(riepilogo.inviataIl)], ['Erogatore', riepilogo.erogatore]
    ]));
    return corpo;
}

function testoAccessibile(numero) {
    return numero === 1 ? '1 avviso da leggere' : numero + ' avvisi da leggere';
}

/** Messaggio del pannello quando il riepilogo non si legge: un accesso negato non si risolve riprovando. */
function problemaRiepilogo(causa, riprova) {
    const definitivo = [403, 404, 409].includes(causa?.stato);
    const messaggio = el('p', definitivo
        ? 'Il dettaglio di questa richiesta non è più consultabile.'
        : 'Dettaglio non disponibile in questo momento.', 'picus-errore');
    messaggio.setAttribute('role', 'alert');
    if (definitivo) return [messaggio];
    const pulsante = el('button', 'Riprova', 'btn btn-secondary btn-sm');
    pulsante.type = 'button';
    pulsante.addEventListener('click', riprova);
    return [messaggio, pulsante];
}

/**
 * Elenco degli avvisi con il suo pannello. Un riepilogo letto resta in memoria: una richiesta annullata non cambia più.
 */
export class AvvisiAnnullamento {
    #elenco;
    #pannello = null;
    #creaPannello;
    #leggi;
    #documento;
    #contenitore;
    #scheda;
    /** Avvisi della pagina mostrata, nell'ordine delle righe. */
    #avvisi = [];
    #righe = new Map();
    #conteggi = null;
    #riepiloghi = new Map();
    /** Riepiloghi chiesti e non ancora arrivati, per richiesta: riaprire lo stesso avviso non li chiede di nuovo. */
    #riepiloghiInArrivo = new Set();
    /** Avvisi la cui lettura è in corso: un doppio clic non la registra due volte. */
    #inLettura = new Set();
    /** Avviso mostrato nel pannello: una risposta arrivata dopo un'altra apertura si scarta. */
    #mostrato = null;
    #pagine = { pagina: 0, totale: 0, dimensione: 1 };

    /**
     * @param {HTMLElement} contenitore elenco {@code #avvisi-annullamento}
     * @param {object} [opzioni]
     * @param {HTMLElement} [opzioni.ospite] vista che il pannello affianca sugli schermi larghi
     * @param {HTMLElement} [opzioni.scheda] scheda «Avvisi», che mostra quanti sono da leggere
     * @param {(url: string, opzioni?: object) => Promise<any>} [opzioni.leggi] chiamata al server
     * @param {Document} [opzioni.documento] documento della pagina
     * @param {Window} [opzioni.finestra] finestra di cui il pannello segue la larghezza
     */
    constructor(contenitore, { ospite = null, scheda = null, leggi = api, documento = globalThis.document,
        finestra = globalThis.window } = {}) {
        this.#leggi = leggi;
        this.#documento = documento;
        this.#scheda = scheda;
        const utente = documento.body?.dataset?.utente;
        // Solo il Banco cerca anche per nome della OPT richiedente: per gli altri il nome non è tra i dati dell'avviso.
        const banco = documento.body?.dataset?.area === 'banco';
        this.#elenco = new ElencoPaginato(contenitore, {
            leggi: (parametri, opzioni) => this.#leggiPagina(parametri, opzioni),
            primaDiMostrare: pagina => this.#mostrata(pagina),
            chiave: riga => riga.dataset.avviso,
            cercaEtichetta: 'Cerca negli avvisi',
            segnaposto: banco ? 'Misura, comune o OPT' : 'Misura o comune',
            filtri: [{
                chiave: 'filtro', etichetta: 'Filtra gli avvisi', pillole: true,
                voci: [['da-leggere', 'Da leggere'], ['appuntamento-perso', 'Con appuntamento perso']]
            }],
            nomi: ['avviso', 'avvisi'],
            vuoto: 'Non hai ricevuto avvisi di annullamento.',
            chiaveStato: utente ? 'picus.lista.' + utente + '.avvisi-annullamento' : null
        });
        this.#contenitore = contenitore;
        this.#creaPannello = () => new PannelloLaterale({
            ospite, etichetta: 'Avviso di annullamento', chiudi: 'Chiudi l’avviso',
            onChiusura: () => this.#chiuso()
        }, finestra);
    }

    /** Dopo un aggiornamento la riga scelta è nuova e il pannello non la conosce: la scelta si toglie qui. */
    #chiuso() {
        this.#mostrato = null;
        for (const riga of this.#contenitore.querySelectorAll('.riga-compatta-apri[aria-current]')) {
            riga.removeAttribute('aria-current');
        }
    }

    /** @returns {PannelloLaterale} il pannello del dettaglio, creato alla prima apertura di un avviso */
    get pannello() {
        this.#pannello ??= this.#creaPannello();
        return this.#pannello;
    }

    /**
     * Rilegge la pagina mostrata con gli stessi filtri.
     *
     * @param {{rilancia?: boolean}} [opzioni] con {@code rilancia} un errore, dopo essere stato mostrato, torna a chi
     *     chiama
     */
    carica({ rilancia = false } = {}) {
        return this.#elenco.carica(false, { rilancia });
    }

    /**
     * Rilettura automatica (#441): la pagina mostrata torna dal server senza spostare chi legge.
     *
     * @param {{automatica?: boolean}} [occasione] quella degli aggiornamenti automatici
     */
    aggiorna(occasione) {
        return this.#elenco.aggiorna(occasione);
    }

    async #leggiPagina(parametri, { automatica = false } = {}) {
        const dati = await this.#leggi(API_ANNULLAMENTI + '?' + parametri, { automatica });
        const adesso = new Date();
        const righe = dati.elementi.map(avviso => rigaAvviso(avviso, pulsante => this.apri(avviso, pulsante), adesso));
        return { ...dati, righe, avvisi: dati.elementi, testo: parametri.get('testo') };
    }

    /** Pagina davvero mostrata: aggiorna righe, conteggi delle pillole e contatore della scheda. */
    #mostrata({ righe, avvisi, conteggi, pagina, dimensione, totale, testo }) {
        this.#avvisi = avvisi;
        this.#righe = new Map(avvisi.map((avviso, indice) => [avviso.id, righe[indice]]));
        this.#pagine = { pagina, dimensione, totale };
        this.#conteggi = { ...conteggi };
        this.#mostraConteggi();
        // Con una ricerca i conteggi valgono solo per i risultati: la scheda conserva quelli di tutto l'elenco.
        if (!testo) this.#mostraContatoreScheda(conteggi.daLeggere);
        const scelto = this.#mostrato && this.#righe.get(this.#mostrato.id)?.querySelector('.riga-compatta-apri');
        scelto?.setAttribute('aria-current', 'true');
        // Con il pannello aperto la riga ridisegnata riprende il fuoco alla chiusura, al posto di quella tolta.
        if (scelto && this.#pannello?.aperto) this.#pannello.riprendiDa(scelto);
    }

    #mostraConteggi() {
        const { tutti, daLeggere, appuntamentoPerso } = this.#conteggi;
        this.#elenco.conteggiFiltro('filtro', { '': tutti, 'da-leggere': daLeggere, 'appuntamento-perso': appuntamentoPerso });
    }

    #mostraContatoreScheda(numero) {
        if (this.#scheda) mostraContatoreVoce(this.#scheda, numero, testoAccessibile(numero));
    }

    /**
     * Apre l'avviso nel pannello: subito misura e attesa, poi il riepilogo letto dal server. Un avviso da leggere
     * diventa letto.
     *
     * @param {object} avviso avviso della pagina
     * @param {HTMLElement} [origine] riga che lo apre
     */
    apri(avviso, origine) {
        this.#mostrato = avviso;
        const noto = this.#riepiloghi.get(avviso.richiestaId);
        this.pannello.apri({
            titolo: avviso.nomeMisura || 'Richiesta annullata',
            corpo: noto ? corpoAnnullamento(noto) : [this.#attesa()],
            piede: this.#piede(avviso),
            origine
        });
        if (!noto) void this.#leggiRiepilogo(avviso);
        void this.#segnaLetto(avviso);
    }

    #attesa() {
        const attesa = el('p', 'Caricamento del dettaglio…', 'picus-meta');
        attesa.setAttribute('role', 'status');
        return attesa;
    }

    async #leggiRiepilogo(avviso) {
        const { richiestaId } = avviso;
        if (this.#riepiloghiInArrivo.has(richiestaId)) return;
        this.#riepiloghiInArrivo.add(richiestaId);
        const mostrato = () => this.#mostrato?.richiestaId === richiestaId;
        try {
            const riepilogo = await this.#leggi('/api/richieste/' + encodeURIComponent(richiestaId) + '/annullamento');
            this.#riepiloghi.set(richiestaId, riepilogo);
            if (mostrato()) {
                this.#pannello.aggiorna({ titolo: riepilogo.nomeMisura || avviso.nomeMisura, corpo: corpoAnnullamento(riepilogo) });
            }
        } catch (causa) {
            registraErrore('Riepilogo dell’annullamento non disponibile', causa);
            if (!mostrato()) return;
            this.#pannello.aggiorna({ corpo: problemaRiepilogo(causa, () => {
                this.#pannello.aggiorna({ corpo: [this.#attesa()] });
                void this.#leggiRiepilogo(avviso);
            }) });
        } finally {
            this.#riepiloghiInArrivo.delete(richiestaId);
        }
    }

    #piede(avviso) {
        const richiesta = el('a', 'Apri la richiesta', 'btn btn-primary');
        richiesta.href = linkRichiesta(avviso.richiestaId, 'avvisi');
        const successivo = el('button', null, 'btn btn-secondary');
        successivo.type = 'button';
        successivo.append(el('span', 'Successivo'), icona('chevron'));
        const indice = this.#posizione(avviso);
        const { pagina, dimensione, totale } = this.#pagine;
        successivo.disabled = indice < 0 || pagina * dimensione + indice + 1 >= totale;
        successivo.addEventListener('click', () => this.#successivo(avviso));
        return [richiesta, successivo];
    }

    /** Posizione dell'avviso nella pagina mostrata, anche dopo un aggiornamento che ne ha riletto i dati. */
    #posizione(avviso) {
        return this.#avvisi.findIndex(voce => voce.id === avviso.id);
    }

    /** Apre l'avviso dopo quello mostrato; dall'ultima riga della pagina passa alla pagina seguente. */
    async #successivo(avviso) {
        let indice = this.#posizione(avviso);
        if (indice < 0) return;
        if (indice + 1 >= this.#avvisi.length) {
            const pagina = this.#pagine.pagina + 1;
            await this.#elenco.vaiA(pagina);
            // Se la pagina seguente non è arrivata, il pannello resta sull'avviso mostrato.
            if (this.#pagine.pagina !== pagina) return;
            indice = -1;
        }
        const prossimo = this.#avvisi[indice + 1];
        if (!prossimo) return;
        this.apri(prossimo, this.#righe.get(prossimo.id)?.querySelector('.riga-compatta-apri'));
    }

    async #segnaLetto(avviso) {
        if (avviso.lettaIl || this.#inLettura.has(avviso.id)) return;
        this.#inLettura.add(avviso.id);
        try {
            await this.#leggi('/api/notifiche/' + encodeURIComponent(avviso.id) + '/lettura', { method: 'POST' });
        } catch (causa) {
            // Un avviso che non c'è più non resta da leggere; per gli altri errori il pallino resta.
            if (causa?.stato !== 404) {
                registraErrore('Lettura dell’avviso non registrata', causa);
                return;
            }
        } finally {
            this.#inLettura.delete(avviso.id);
        }
        avviso.lettaIl = new Date().toISOString();
        segnaRigaLetta(this.#righe.get(avviso.id));
        if (this.#conteggi) {
            this.#conteggi.daLeggere = Math.max(0, this.#conteggi.daLeggere - 1);
            this.#mostraConteggi();
            if (!this.#elenco.ricerca.value.trim()) {
                this.#mostraContatoreScheda(this.#conteggi.daLeggere);
            }
        }
        this.#documento.dispatchEvent?.(new CustomEvent(NOTIFICHE_LETTE));
    }
}

let avvisi;

/**
 * Avvia la vista «Avvisi» della dashboard, o rilegge la pagina mostrata se è già avviata. La prima lettura la fanno
 * gli aggiornamenti automatici quando sono pronti, così vale anche come riallineamento; poi un avviso nuovo o letto
 * altrove la rilegge da sola (#441).
 *
 * @returns {Promise<void> | undefined} la lettura della pagina, se la vista era già avviata
 */
export function caricaAvvisiAnnullamento(documento = globalThis.document) {
    if (avvisi) return avvisi.carica();
    const contenitore = documento.getElementById('avvisi-annullamento');
    if (!contenitore) return undefined;
    const vista = new AvvisiAnnullamento(contenitore, {
        ospite: documento.getElementById('richieste-view-avvisi'),
        scheda: documento.getElementById('richieste-tab-avvisi'),
        documento
    });
    avvisi = vista;
    iscrivi('notifiche', occasione => vista.aggiorna(occasione), { primaLettura: ({ rilancia }) => vista.carica({ rilancia }) });
    return undefined;
}
