import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { corpoAnnullamento } from './avvisi-annullamento-area.js';
import { el } from './dom.js';
import { mostraAttesa } from './esiti-form.js';
import { ElencoPaginato } from './elenco-paginato.js';
import { ascolta, EVENTI } from './eventi-area.js';
import { ilGiorno } from './formato-data.js';
import {
    appuntamentoPannello, datiPannello, esitoPannello, fattiPannello, icona, rigaCompatta, sezionePannello
} from './pannello-contenuti.js';
import { PannelloLaterale } from './pannello-laterale.js';
import { registraErrore } from './registro-errori.js';
import { etichetta, linkRichiesta } from './richieste-area.js';

/**
 * Archivio degli esiti del Banco: righe compatte con ricerca, pillole degli esiti con i loro conteggi, periodo e
 * ordine. Una riga apre nel pannello laterale com'è finita la richiesta; «Apri la richiesta» porta al dettaglio e il
 * ritorno ritrova la stessa vista.
 */

/** Pallino di ogni esito: verde la conferma, rosso il rifiuto, grigio l'annullamento. */
const PUNTI = Object.freeze({ CONFERMATA: 'ok', RIFIUTATA: 'no', ANNULLATA: 'spento' });
const DESTINATARI = Object.freeze({ PERSONA: 'Persona', NUCLEO: 'Nucleo familiare' });

const formato = opzioni => new Intl.DateTimeFormat('it-IT', { timeZone: 'Europe/Rome', ...opzioni });
const GIORNO = formato({ day: 'numeric', month: 'short', year: 'numeric' });
const ORA = formato({ hour: '2-digit', minute: '2-digit' });
const NUMERO_GIORNO = formato({ day: 'numeric' });
const PER_ESTESO = formato({ weekday: 'long', day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' });

/** Esito della riga com'è ora: se cambia, per esempio per un annullamento dopo la conferma, il riepilogo si rilegge. */
function firmaEsito({ richiesta, statoPrimaAnnullamento, esitoIl }) {
    return [richiesta.stato, statoPrimaAnnullamento ?? '', esitoIl ?? ''].join('|');
}

function esitoDellaRiga({ richiesta, statoPrimaAnnullamento }) {
    if (richiesta.stato === 'ANNULLATA' && statoPrimaAnnullamento === 'CONFERMATA') return 'Annullata dopo la conferma';
    return richiesta.etichettaStato ?? etichetta(richiesta.stato);
}

function dataEsito(istante) {
    if (!istante) return el('span', 'Senza data', 'picus-meta');
    const nodo = el('time', GIORNO.format(new Date(istante)));
    nodo.dateTime = istante;
    return nodo;
}

/**
 * Riga dell'archivio: misura, poi esito, comune e OPT richiedente, e la data dell'esito. Nessun dato delle persone
 * assistite.
 *
 * @param {object} voce riga di {@code GET /api/richieste/archivio}
 * @param {(pulsante: HTMLButtonElement) => void} apri chiamata al clic
 */
export function rigaArchivio(voce, apri) {
    const { richiesta } = voce;
    const riga = rigaCompatta({
        titolo: richiesta.nomeMisura || 'Nome della misura non disponibile',
        sotto: [esitoDellaRiga(voce), voce.comune, voce.optRichiedente].filter(Boolean).join(' · '),
        quando: dataEsito(voce.esitoIl),
        punto: PUNTI[richiesta.stato],
        apri
    });
    riga.dataset.richiestaId = richiesta.id;
    return riga;
}

/** «Dopo 9 giorni dall’invio, con 2 erogatori contattati.» */
export function percorsoFinoAllEsito({ giorniAllEsito: giorni, erogatoriContattati: erogatori = 0 }) {
    const contatti = erogatori === 0 ? 'senza erogatori contattati'
        : erogatori === 1 ? 'con 1 erogatore contattato' : 'con ' + erogatori + ' erogatori contattati';
    if (giorni == null) return contatti.charAt(0).toUpperCase() + contatti.slice(1) + '.';
    const quando = giorni <= 0 ? 'Lo stesso giorno dell’invio'
        : giorni === 1 ? 'Il giorno dopo l’invio' : 'Dopo ' + giorni + ' giorni dall’invio';
    return quando + ', ' + contatti + '.';
}

function titoloEsito({ stato, etichettaStato, esitoIl }) {
    const nome = etichettaStato ?? etichetta(stato);
    if (!esitoIl) return nome;
    const data = new Date(esitoIl);
    return nome + ' ' + ilGiorno(GIORNO.format(data)) + ' alle ' + ORA.format(data);
}

function destinatario({ tipoDestinatario, personeNucleo }) {
    const testo = DESTINATARI[tipoDestinatario];
    if (tipoDestinatario !== 'NUCLEO' || !personeNucleo) return testo;
    return testo + ', ' + personeNucleo + (personeNucleo === 1 ? ' persona' : ' persone');
}

function referente(dati) {
    return dati && [dati.nome, dati.telefono].filter(Boolean).join(' · ');
}

/**
 * Corpo del pannello per una richiesta conclusa. L'annullata si mostra come nell'avviso di annullamento; la
 * confermata aggiunge appuntamento, erogatore e referente.
 *
 * @param {object} riepilogo risposta di {@code GET /api/richieste/{id}/esito}
 * @returns {Node[]} blocchi del pannello
 */
export function corpoEsito(riepilogo) {
    if (riepilogo.stato === 'ANNULLATA') return corpoAnnullamento({ ...riepilogo, annullataIl: riepilogo.esitoIl });
    const corpo = [
        fattiPannello([['pin', riepilogo.comune], ['building', riepilogo.optRichiedente], ['people', destinatario(riepilogo)]]),
        esitoPannello({
            tono: riepilogo.stato === 'CONFERMATA' ? 'ok' : 'no', titolo: titoloEsito(riepilogo),
            testo: percorsoFinoAllEsito(riepilogo)
        })
    ];
    const { appuntamento } = riepilogo;
    if (appuntamento?.dataOra) {
        const data = new Date(appuntamento.dataOra);
        corpo.push(sezionePannello('Appuntamento'), appuntamentoPannello({
            giorno: NUMERO_GIORNO.format(data), quando: PER_ESTESO.format(data),
            dove: appuntamento.luogo || (appuntamento.aDistanza ? 'A distanza' : null)
        }));
    }
    corpo.push(datiPannello([['Erogatore', riepilogo.erogatore], ['Referente', referente(riepilogo.referente)]]));
    return corpo;
}

function inAttesa() {
    const attesa = el('p', null, 'picus-meta');
    attesa.setAttribute('role', 'status');
    mostraAttesa(attesa, 'Caricamento del dettaglio');
    return attesa;
}

/** Messaggio del pannello quando il riepilogo non si legge: un accesso negato non si risolve riprovando. */
function riepilogoMancante(causa, riprova) {
    const definitivo = [403, 404, 409].includes(causa?.stato);
    const messaggio = el('p', definitivo
        ? 'Il dettaglio di questa richiesta non è consultabile.'
        : 'Dettaglio non disponibile. Riprova tra poco.', 'picus-esito picus-errore');
    messaggio.setAttribute('role', 'alert');
    if (definitivo) return [messaggio];
    const pulsante = el('button', 'Riprova', 'btn btn-secondary btn-sm');
    pulsante.type = 'button';
    pulsante.addEventListener('click', riprova);
    return [messaggio, pulsante];
}

/**
 * Elenco dell'archivio con il suo pannello. Un riepilogo letto resta in memoria finché la riga ha lo stesso esito; un
 * annullamento dopo la conferma, visto rileggendo l'elenco, lo fa rileggere e aggiorna il pannello se è aperto, anche
 * quando la riga esce dalla pagina perché non rispetta più il filtro.
 */
export class ArchivioEsiti {
    #elenco;
    #contenitore;
    #leggi;
    #pannello = null;
    #creaPannello;
    /** Voci della pagina mostrata, nell'ordine, con la riga di ciascuna. */
    #voci = [];
    #posizione = { pagina: 0, dimensione: 1, totale: 0 };
    /** Riepiloghi letti, per richiesta, con l'esito della riga a cui valgono: {firma, riepilogo}. */
    #riepiloghi = new Map();
    /**
     * Esito di ogni richiesta come l'ha dato l'ultima lettura dell'elenco, null se la richiesta è uscita dall'elenco:
     * una risposta per un esito superato si scarta.
     */
    #firme = new Map();
    /** Richiesta mostrata nel pannello: una risposta arrivata dopo un'altra apertura si scarta. */
    #mostrata = null;
    /** Voce da cui è stata aperta la richiesta del pannello. */
    #voceMostrata = null;
    /** Azioni del piede mostrato: «Successivo» si riallinea a ogni lettura dell'elenco senza rifare il piede. */
    #piedeMostrato = null;
    /**
     * Ultima azione sul pannello: ogni apertura, chiusura o «Successivo» la cambia. «Successivo» che aspetta la pagina
     * seguente apre la prima richiesta solo se nel frattempo non è arrivata un'altra azione.
     */
    #azione = 0;
    #documento;

    /**
     * @param {HTMLElement} contenitore elenco {@code #archivio-esiti}
     * @param {object} [opzioni]
     * @param {HTMLElement} [opzioni.ospite] vista che il pannello affianca sugli schermi larghi
     * @param {(url: string, opzioni?: {condividi?: boolean}) => Promise<any>} [opzioni.leggi] chiamata al server
     * @param {Document} [opzioni.documento] documento della pagina
     * @param {Window} [opzioni.finestra] finestra di cui il pannello segue la larghezza
     */
    constructor(contenitore, { ospite = null, leggi = api, documento = globalThis.document,
        finestra = globalThis.window } = {}) {
        this.#contenitore = contenitore;
        this.#leggi = leggi;
        this.#documento = documento;
        const utente = documento.body?.dataset?.utente;
        this.#elenco = new ElencoPaginato(contenitore, {
            leggi: (parametri, opzioni) => this.#leggiPagina(parametri, opzioni),
            primaDiMostrare: (pagina, opzioni) => this.#paginaMostrata(pagina, opzioni),
            chiave: riga => riga.dataset.richiestaId,
            cercaEtichetta: 'Cerca nell’archivio',
            segnaposto: 'Misura, comune o OPT',
            filtri: [{
                chiave: 'esito', etichetta: 'Filtra per esito', pillole: true,
                voci: [['confermata', 'Confermate'], ['rifiutata', 'Rifiutate'], ['annullata', 'Annullate']]
            }],
            ordine: { iniziale: 'recenti', voci: [['recenti', 'Più recenti'], ['meno-recenti', 'Meno recenti']] },
            periodo: true,
            nomi: ['esito', 'esiti'],
            vuoto: 'Nessuna richiesta ha ancora un esito. Le richieste confermate, rifiutate o annullate compariranno qui.',
            chiaveStato: utente ? 'picus.lista.' + utente + '.archivio-esiti' : null
        });
        this.#creaPannello = () => new PannelloLaterale({
            ospite, etichetta: 'Esito', chiudi: 'Chiudi l’esito', onChiusura: () => this.#chiuso()
        }, finestra);
    }

    /** @returns {PannelloLaterale} il pannello del dettaglio, creato alla prima apertura */
    get pannello() {
        this.#pannello ??= this.#creaPannello();
        return this.#pannello;
    }

    /** Rilegge la pagina mostrata con gli stessi filtri. */
    carica() {
        return this.#elenco.carica();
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
        const dati = await this.#leggi('/api/richieste/archivio?' + parametri, { automatica });
        const voci = dati.elementi.map(voce => {
            const riga = rigaArchivio(voce, pulsante => this.apri(voce, pulsante));
            return { voce, riga };
        });
        return { ...dati, righe: voci.map(({ riga }) => riga), voci };
    }

    #paginaMostrata({ voci, conteggi, pagina, dimensione, totale }, { automatica = false } = {}) {
        const precedente = this.#posizione.pagina;
        this.#voci = voci;
        this.#posizione = { pagina, dimensione, totale };
        for (const { voce } of voci) this.#esitoLetto(voce, { automatica });
        // L'elenco è cambiato sotto il pannello se si è riletta la stessa pagina o se ElencoPaginato è tornato da solo
        // indietro perché quella mostrata non esiste più. Un passaggio di pagina scelto, anche con «Successivo», parte
        // invece da una pagina che esiste ancora, e la richiesta mostrata non si rilegge.
        if (pagina === precedente || precedente * dimensione >= totale) this.#mostrataFuoriElenco({ automatica });
        if (conteggi) {
            const { tutti, confermate, rifiutate, annullate } = conteggi;
            this.#elenco.conteggiFiltro('esito', { '': tutti, confermata: confermate, rifiutata: rifiutate, annullata: annullate });
        }
        const scelta = this.#voci.find(({ voce }) => voce.richiesta.id === this.#mostrata);
        if (scelta) this.#voceMostrata = scelta.voce;
        const rigaScelta = scelta?.riga.querySelector('.riga-compatta-apri');
        rigaScelta?.setAttribute('aria-current', 'true');
        // Con il pannello aperto la riga ridisegnata riprende il fuoco alla chiusura, al posto di quella tolta.
        if (rigaScelta && this.#pannello?.aperto) this.#pannello.riprendiDa(rigaScelta);
        this.#riallineaSuccessivo();
    }

    /** Registra l'esito della riga; se è cambiato il riepilogo noto non vale più e il pannello aperto si rilegge. */
    #esitoLetto(voce, opzioni) {
        const { id } = voce.richiesta;
        const firma = firmaEsito(voce);
        const precedente = this.#firme.get(id);
        this.#firme.set(id, firma);
        if (precedente === undefined || precedente === firma) return;
        this.#riepiloghi.delete(id);
        if (this.#mostrata !== id) return;
        this.#pannello.aggiorna({ corpo: [inAttesa()] });
        void this.#leggiRiepilogo(voce, firma, opzioni);
    }

    /**
     * L'elenco riletto non contiene più la richiesta del pannello aperto (per esempio è stata annullata e il filtro è
     * «Confermate», anche quando era l'unica dell'ultima pagina e l'elenco è tornato a quella prima): il pannello resta
     * aperto e si aggiorna leggendo la richiesta per identificativo. Chi cambia pagina, anche con «Successivo», non la
     * rilegge.
     */
    #mostrataFuoriElenco(opzioni) {
        const voce = this.#voceMostrata;
        if (!voce || !this.#pannello?.aperto || this.#indice(voce.richiesta.id) >= 0) return;
        const { id } = voce.richiesta;
        this.#riepiloghi.delete(id);
        this.#firme.set(id, null);
        this.#pannello.aggiorna({ corpo: [inAttesa()] });
        void this.#leggiRiepilogo(voce, null, opzioni);
    }

    /**
     * Dopo una lettura dell'elenco «Successivo» segue la posizione aggiornata della richiesta mostrata: si attiva se
     * dopo di lei è arrivato un esito, si disattiva se quello che la seguiva è sparito. Il pulsante resta lo stesso;
     * se aveva il fuoco e si disattiva, il fuoco passa ad «Apri la richiesta».
     */
    #riallineaSuccessivo() {
        if (this.#mostrata === null || !this.#piedeMostrato) return;
        const { apri, successivo } = this.#piedeMostrato;
        const disattivo = !this.#haSuccessivo(this.#mostrata);
        if (successivo.disabled === disattivo) return;
        const conFuoco = this.#documento.activeElement === successivo;
        successivo.disabled = disattivo;
        if (conFuoco && disattivo) apri.focus();
    }

    /** Dopo un aggiornamento la riga scelta è nuova e il pannello non la conosce: la scelta si toglie qui. */
    #chiuso() {
        this.#azione += 1;
        this.#mostrata = null;
        this.#voceMostrata = null;
        this.#piedeMostrato = null;
        for (const riga of this.#contenitore.querySelectorAll('.riga-compatta-apri[aria-current]')) {
            riga.removeAttribute('aria-current');
        }
    }

    /**
     * Apre l'esito nel pannello: subito la misura, poi il riepilogo letto dal server.
     *
     * @param {object} voce voce della pagina
     * @param {HTMLElement} [origine] riga che lo apre
     */
    apri(voce, origine) {
        const { id, nomeMisura } = voce.richiesta;
        this.#azione += 1;
        this.#mostrata = id;
        this.#voceMostrata = voce;
        this.#firme.set(id, firmaEsito(voce));
        const noto = this.#riepilogoNoto(voce);
        this.pannello.apri({
            titolo: nomeMisura || 'Richiesta conclusa',
            corpo: noto ? corpoEsito(noto) : [inAttesa()],
            piede: this.#piede(voce),
            origine
        });
        if (!noto) void this.#leggiRiepilogo(voce);
    }

    #riepilogoNoto(voce) {
        const noto = this.#riepiloghi.get(voce.richiesta.id);
        return noto?.firma === firmaEsito(voce) ? noto.riepilogo : null;
    }

    /**
     * Legge il riepilogo per l'esito indicato, senza condividere una lettura già in volo che potrebbe valere per un
     * esito precedente; la risposta si scarta se nel frattempo l'esito della riga è cambiato.
     *
     * @param {object} voce voce della richiesta
     * @param {string | null} firma esito atteso, null per una richiesta che non è più nell'elenco
     * @param {{automatica?: boolean}} [opzioni] con {@code automatica} la lettura segue una rilettura automatica
     */
    async #leggiRiepilogo(voce, firma = firmaEsito(voce), { automatica = false } = {}) {
        const { id } = voce.richiesta;
        const attuale = () => this.#firme.get(id) === firma;
        try {
            const riepilogo = await this.#leggi('/api/richieste/' + encodeURIComponent(id) + '/esito',
                { condividi: false, automatica });
            if (!attuale()) return;
            if (firma !== null) this.#riepiloghi.set(id, { firma, riepilogo });
            if (this.#mostrata === id) this.#pannello.aggiorna({ corpo: corpoEsito(riepilogo) });
        } catch (causa) {
            registraErrore('Riepilogo dell’esito non disponibile', causa);
            if (this.#mostrata !== id || !attuale()) return;
            this.#pannello.aggiorna({ corpo: riepilogoMancante(causa, () => {
                this.#pannello.aggiorna({ corpo: [inAttesa()] });
                void this.#leggiRiepilogo(voce, firma);
            }) });
        }
    }

    #indice(id) {
        return this.#voci.findIndex(({ voce }) => voce.richiesta.id === id);
    }

    /** @returns {boolean} se nell'elenco, anche nelle pagine seguenti, c'è un esito dopo quello indicato */
    #haSuccessivo(id) {
        const { pagina, dimensione, totale } = this.#posizione;
        const indice = this.#indice(id);
        return indice >= 0 && pagina * dimensione + indice + 1 < totale;
    }

    #piede(voce) {
        const { id } = voce.richiesta;
        const apriRichiesta = el('a', 'Apri la richiesta', 'btn btn-primary');
        apriRichiesta.href = linkRichiesta(id, 'archivio');
        const successivo = el('button', null, 'btn btn-secondary');
        successivo.type = 'button';
        successivo.append(el('span', 'Successivo'), icona('chevron'));
        successivo.disabled = !this.#haSuccessivo(id);
        successivo.addEventListener('click', () => this.#apriSuccessivo(id));
        this.#piedeMostrato = { apri: apriRichiesta, successivo };
        return [apriRichiesta, successivo];
    }

    /**
     * Apre l'esito che segue; dall'ultima riga della pagina passa alla pagina seguente, se arriva. Se durante l'attesa
     * il pannello si chiude o si apre un'altra richiesta, l'elenco mostra comunque la pagina nuova ma il pannello resta
     * com'è: vale l'ultima azione.
     */
    async #apriSuccessivo(id) {
        const indice = this.#indice(id);
        if (indice < 0) return;
        let prossima = this.#voci[indice + 1];
        if (!prossima) {
            const pagina = this.#posizione.pagina + 1;
            this.#azione += 1;
            const azione = this.#azione;
            await this.#elenco.vaiA(pagina);
            // Il dialog chiuso è già non aperto prima che arrivi l'evento «close», che cambia l'azione.
            if (azione !== this.#azione || !this.#pannello?.aperto || this.#posizione.pagina !== pagina) return;
            prossima = this.#voci[0];
        }
        if (prossima) this.apri(prossima.voce, prossima.riga.querySelector('.riga-compatta-apri'));
    }
}

/**
 * Collega la scheda «Archivio» del Banco: la prima lettura parte quando la scheda diventa visibile. Un esito nuovo o
 * cambiato (#441) rilegge l'archivio sullo schermo; nascosto, lo rilegge quando torna visibile. Ricerca, esito,
 * periodo, ordine e pagina restano nella sessione, così il ritorno dal dettaglio ritrova la stessa vista.
 *
 * @param {{documento?: Document, leggi?: (url: string) => Promise<any>, finestra?: Window,
 *     segui?: typeof iscrivi}} [opzioni] documento, lettura delle pagine, finestra del pannello e iscrizione agli
 *     aggiornamenti automatici
 * @returns {Promise<void> | undefined} la prima lettura, se la scheda è già visibile
 */
export function initArchivioEsiti({
    documento = document, leggi = api, finestra = globalThis.window, segui = iscrivi
} = {}) {
    const box = documento.getElementById('archivio-esiti');
    const vista = documento.getElementById('richieste-view-archivio');
    const sezione = documento.getElementById('richieste');
    if (!box || !vista) return undefined;
    const archivio = new ArchivioEsiti(box, { ospite: vista, leggi, documento, finestra });
    let letto = false;
    const visibile = () => !vista.hidden && !sezione?.hidden;
    const caricaSeVisibile = () => {
        if (letto || !visibile()) return undefined;
        letto = true;
        return archivio.carica();
    };
    segui('richieste', occasione => {
        if (!letto) return undefined;
        if (visibile()) return archivio.aggiorna(occasione);
        letto = false;
        return undefined;
    });
    for (const nome of [EVENTI.SEZIONE_MOSTRATA, EVENTI.SCHEDA_MOSTRATA]) ascolta(nome, caricaSeVisibile, { documento });
    return caricaSeVisibile();
}
