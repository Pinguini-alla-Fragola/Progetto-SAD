import { api } from './area-client.js';
import { LetturaRecente, annullata } from './lettura-recente.js';
import { registraErrore } from './registro-errori.js';

/**
 * Aggiornamenti automatici della pagina (#441). Un solo flusso {@code /api/eventi} per scheda porta i segnali del
 * server, che dicono solo cosa rileggere; le viste si iscrivono agli argomenti che mostrano e rileggono con le loro API.
 *
 * <p>Il flusso resta aperto solo nella scheda visibile: si chiude dopo un minuto nascosta e si riapre al ritorno. A ogni
 * {@code pronto}, la prima apertura e ogni riconnessione, ogni vista si riallinea una volta, perché può aver letto i
 * suoi dati prima che il server la seguisse: così si chiude qualunque buco. Una vista può lasciare agli aggiornamenti
 * anche la sua prima lettura, che allora parte al primo {@code pronto} e vale per entrambe le cose. Al ritorno alla scheda con il flusso
 * ancora aperto i segnali non sono andati persi: si rileggono solo le viste la cui ultima lettura non è riuscita e
 * quelle che chiedono di rileggersi a ogni ritorno, come la Coda del Banco che registra la sua apertura. Se il
 * flusso resta giù, le viste rileggono ogni minuto e la testata mostra «Non aggiornato» con «Ricarica».
 * Con la sessione terminata (401) tutto si ferma: la prossima azione dell'utente mostra il messaggio di sempre.</p>
 */

/** Flusso degli aggiornamenti della sessione. */
export const PERCORSO_EVENTI = '/api/eventi';
/** Argomenti dei segnali del server: ogni vista si iscrive a quelli dei dati che mostra. */
export const ARGOMENTI = Object.freeze(['richieste', 'contatti', 'notifiche', 'comunicazioni', 'utenze', 'catalogo',
    'monitoraggio', 'impostazioni', 'registro']);

/** Segnali che arrivano insieme diventano una sola lettura per vista. */
export const ACCORPAMENTO = 150;
/** Una scheda nascosta da un minuto chiude il flusso. */
export const CHIUSURA_NASCOSTA = 60_000;
/** Senza messaggi per un minuto (il battito arriva ogni 25 secondi) il flusso si considera perso. */
export const GUARDIA = 60_000;
/** Il ripiego parte se il flusso resta giù per mezzo minuto... */
export const RIPIEGO_DOPO = 30_000;
/** ...e riallinea le viste ogni minuto finché il flusso non torna. */
export const RIPIEGO_OGNI = 60_000;
/** La prima lettura di una vista aspetta il primo {@code pronto} al massimo un secondo. */
export const PRIMA_LETTURA_ENTRO = 1_000;
/** Attesa prima di riaprire un flusso rifiutato dal server, raddoppiata a ogni rifiuto fino al massimo. */
export const ATTESA_MINIMA = 2_000;
export const ATTESA_MASSIMA = 60_000;

const CHIUSO = 2; // EventSource.CLOSED, anche dove EventSource non c'è
const ANNUNCIO_FERMI = 'La pagina non si aggiorna da sola. Usa «Ricarica» per rileggere i dati.';
const ANNUNCIO_INDIETRO = 'La pagina è cambiata mentre la usavi. Usa «Ricarica» per vederla aggiornata.';
const ANNUNCIO_RIPRESI = 'La pagina torna ad aggiornarsi da sola.';

/** Identificativo della risorsa cambiata, se il segnale lo porta. */
function risorsa(evento) {
    try {
        return JSON.parse(evento.data)?.id ?? null;
    } catch {
        return null;
    }
}

/** Gli aggiornamenti di una pagina: il flusso, i suoi tempi, le viste iscritte e l'avviso della testata. */
class Aggiornamenti {
    #iscrizioni = new Set();
    #timer = { guardia: null, tentativo: null, nascosta: null, giu: null, ripiego: null };
    #flusso = null;
    #attivo = false;
    #terminato = false;
    #avviati = false;
    #attesa = ATTESA_MINIMA;
    #avviso = null;
    #annuncio = null;
    /** Flusso giù da abbastanza tempo: le viste rileggono ogni minuto. */
    #fermo = false;
    /** Una vista ha novità che non può mostrare da sola finché chi la usa non sceglie «Ricarica». */
    #indietro = false;
    /** Dice se il flusso è attivo adesso: una lettura lo chiede quando decide, non quando parte. */
    #collegato = () => this.#attivo;

    constructor({ documento, apri, verifica, casuale }) {
        this.documento = documento;
        this.creaFlusso = apri;
        this.verifica = verifica;
        this.casuale = casuale;
    }

    #visibile() {
        return this.documento?.visibilityState !== 'hidden';
    }

    #ferma(nome) {
        clearTimeout(this.#timer[nome]);
        clearInterval(this.#timer[nome]);
        this.#timer[nome] = null;
    }

    /** Rilegge la vista dopo l'accorpamento; una lettura in corso ne fa partire un'altra subito dopo. */
    #programma(iscrizione) {
        if (iscrizione.attesa || !this.#iscrizioni.has(iscrizione)) return;
        iscrizione.attesa = setTimeout(() => {
            iscrizione.attesa = null;
            void this.#esegui(iscrizione);
        }, ACCORPAMENTO);
    }

    #esegui(iscrizione) {
        if (iscrizione.inCorso) {
            iscrizione.daRipetere = true;
            return iscrizione.inCorso;
        }
        iscrizione.inCorso = this.#rileggi(iscrizione).finally(() => { iscrizione.inCorso = null; });
        return iscrizione.inCorso;
    }

    async #rileggi(iscrizione) {
        do {
            iscrizione.daRipetere = false;
            const { chiesta, segnalata: segnale } = iscrizione;
            const prima = iscrizione.primaDaFare;
            iscrizione.primaDaFare = null;
            iscrizione.chiesta = false;
            iscrizione.segnalata = false;
            try {
                // Solo la prima lettura, che fa parte dell'apertura della pagina, e la rilettura chiesta con «Ricarica»
                // sono attività di chi usa la pagina.
                const automatica = !chiesta && !prima;
                // Con {@code rilancia} la vista rilancia l'errore dopo averlo mostrato: così una lettura non riuscita si ripete
                // al ritorno sulla scheda.
                await (prima ?? iscrizione.aggiorna)({ chiesta, segnale, automatica, rilancia: true, collegato: this.#collegato });
                iscrizione.fallita = false;
            } catch (causa) {
                // Una lettura annullata da una più recente non è un errore: quella nuova porta i dati.
                if (annullata(causa)) continue;
                iscrizione.fallita = true;
                registraErrore('Aggiornamento automatico non riuscito', causa);
            }
        } while (iscrizione.daRipetere && this.#iscrizioni.has(iscrizione));
    }

    #recapita(argomento, id) {
        for (const iscrizione of this.#iscrizioni) {
            const perId = iscrizione.id == null || id == null || iscrizione.id === id;
            if (!iscrizione.argomenti.has(argomento) || !perId) continue;
            iscrizione.segnalata = true;
            this.#programma(iscrizione);
        }
    }

    /**
     * Ogni vista si riallinea una volta, insieme alle riletture già in attesa. Una vista che aspetta la sua prima
     * lettura la fa adesso, senza attendere l'accorpamento: è anche il suo riallineamento.
     */
    #riallinea() {
        for (const iscrizione of this.#iscrizioni) {
            if (iscrizione.prima) this.#primaLettura(iscrizione);
            else if (iscrizione.riallinea) this.#programma(iscrizione);
        }
    }

    /**
     * La prima lettura parte al primo {@code pronto}, quando il server segue già la scheda: così vale anche come
     * riallineamento e la vista non legge due volte all'apertura della pagina. Con il flusso già attivo parte subito;
     * se il {@code pronto} tarda (flusso giù, scheda nascosta, pagina senza aggiornamenti) parte entro un secondo.
     */
    #attendiPrimaLettura(iscrizione) {
        if (this.#attivo || this.#terminato) {
            this.#primaLettura(iscrizione);
            return;
        }
        iscrizione.attesaPrima = setTimeout(() => this.#primaLettura(iscrizione), PRIMA_LETTURA_ENTRO);
    }

    #primaLettura(iscrizione) {
        clearTimeout(iscrizione.attesaPrima);
        iscrizione.attesaPrima = null;
        if (!iscrizione.prima || !this.#iscrizioni.has(iscrizione)) return;
        iscrizione.primaDaFare = iscrizione.prima;
        iscrizione.prima = null;
        // Un riallineamento già in attesa sarebbe una seconda lettura degli stessi dati.
        clearTimeout(iscrizione.attesa);
        iscrizione.attesa = null;
        void this.#esegui(iscrizione);
    }

    /** Si rileggono le viste la cui ultima lettura automatica non è riuscita e quelle da rileggere a ogni ritorno. */
    #recuperaAlRitorno() {
        for (const iscrizione of this.#iscrizioni) {
            if (iscrizione.fallita || iscrizione.alRitorno) this.#programma(iscrizione);
        }
    }

    /**
     * Mostra o toglie «Non aggiornato»: con il flusso giù o con novità che una vista non può mostrare da sola. I lettori
     * di schermo sentono quando la pagina smette e torna ad aggiornarsi. «Ricarica» sparisce con l'avviso: chi l'ha
     * usato con la tastiera riparte dal contenuto della pagina invece di perdere il focus.
     */
    #mostraAvviso() {
        const mostra = this.#fermo || this.#indietro;
        const avviso = this.#avviso;
        if (!avviso || avviso.hidden === !mostra) return;
        const focusNellAvviso = !mostra && Boolean(avviso.contains?.(this.documento.activeElement));
        avviso.hidden = !mostra;
        if (this.#annuncio) this.#annuncio.textContent = this.#testoAnnuncio(mostra);
        if (focusNellAvviso) this.documento.getElementById?.('contenuto')?.focus({ preventScroll: true });
    }

    #testoAnnuncio(mostra) {
        if (mostra) return this.#indietro ? ANNUNCIO_INDIETRO : ANNUNCIO_FERMI;
        // A sessione finita la pagina non riprende: il server porterà all'accesso.
        return this.#terminato ? '' : ANNUNCIO_RIPRESI;
    }

    #armaGuardia() {
        this.#ferma('guardia');
        this.#timer.guardia = setTimeout(() => {
            this.#chiudi();
            this.#apri();
        }, GUARDIA);
    }

    #apri() {
        if (this.#terminato || this.#flusso || !this.#visibile()) return;
        const aperto = this.creaFlusso(PERCORSO_EVENTI);
        this.#flusso = aperto;
        const seAttuale = gestore => evento => {
            if (this.#flusso === aperto) gestore(evento);
        };
        aperto.addEventListener('pronto', seAttuale(() => this.#suPronto()));
        aperto.addEventListener('battito', seAttuale(() => this.#armaGuardia()));
        for (const argomento of ARGOMENTI) {
            aperto.addEventListener(argomento, seAttuale(evento => {
                this.#armaGuardia();
                this.#recapita(argomento, risorsa(evento));
            }));
        }
        aperto.addEventListener('sostituito', seAttuale(() => this.#suSostituito()));
        aperto.addEventListener('error', seAttuale(() => this.#suErrore()));
        this.#armaGuardia();
        this.#segnaGiu();
    }

    #chiudi() {
        this.#flusso?.close();
        this.#flusso = null;
        this.#attivo = false;
        this.#ferma('guardia');
    }

    /**
     * Il server segue la scheda da qui in poi: ogni vista si riallinea, perché le sue letture, anche quelle fatte
     * mentre il flusso si apriva o si riconnetteva, possono non vedere i cambiamenti avvenuti prima di questo momento.
     */
    #suPronto() {
        this.#attivo = true;
        this.#attesa = ATTESA_MINIMA;
        this.#armaGuardia();
        this.#ferma('giu');
        this.#ferma('ripiego');
        this.#fermo = false;
        this.#mostraAvviso();
        this.#riallinea();
    }

    /**
     * Il server ha chiuso questo flusso per uno più recente della stessa sessione o dello stesso account (#440): non
     * si riapre da solo. La scheda passa subito al ripiego e riapre il flusso quando torna in primo piano o con
     * «Ricarica».
     */
    #suSostituito() {
        this.#chiudi();
        this.#avviaRipiego();
    }

    /**
     * Un calo di rete lascia il flusso in riconnessione: ci pensa il browser e il {@code pronto} successivo
     * riallinea. Un errore HTTP (401, 502 durante un rilascio, 503 oltre i limiti) lo chiude: si riprova con attesa
     * crescente, dopo aver controllato che la sessione ci sia ancora.
     */
    #suErrore() {
        this.#attivo = false;
        if (this.#flusso.readyState === CHIUSO) {
            this.#chiudi();
            this.#pianificaTentativo();
        }
        this.#segnaGiu();
    }

    #pianificaTentativo() {
        this.#ferma('tentativo');
        const attesa = this.#attesa;
        const ritardo = attesa / 2 + this.casuale() * attesa / 2;
        this.#attesa = Math.min(attesa * 2, ATTESA_MASSIMA);
        this.#timer.tentativo = setTimeout(() => this.#tenta(), ritardo);
    }

    async #tenta() {
        this.#timer.tentativo = null;
        if (this.#terminato || this.#flusso || !this.#visibile()) return;
        try {
            await this.verifica({ automatica: true });
        } catch (causa) {
            if (causa?.stato === 401) this.#termina();
            else this.#pianificaTentativo();
            return;
        }
        this.#apri();
    }

    #segnaGiu() {
        const timer = this.#timer;
        if (this.#attivo || timer.giu || timer.ripiego || this.#terminato) return;
        timer.giu = setTimeout(() => this.#avviaRipiego(), RIPIEGO_DOPO);
    }

    #avviaRipiego() {
        this.#ferma('giu');
        if (this.#terminato || this.#timer.ripiego) return;
        this.#fermo = true;
        this.#mostraAvviso();
        this.#riallinea();
        this.#timer.ripiego = setInterval(() => {
            if (this.#visibile()) this.#riallinea();
        }, RIPIEGO_OGNI);
    }

    #termina() {
        this.#terminato = true;
        this.#chiudi();
        for (const nome of Object.keys(this.#timer)) this.#ferma(nome);
        this.#fermo = false;
        this.#indietro = false;
        this.#mostraAvviso();
    }

    /** Riapre subito un flusso chiuso, senza aspettare il prossimo tentativo. */
    #riapri() {
        if (this.#terminato || this.#flusso) return;
        this.#ferma('tentativo');
        this.#attesa = ATTESA_MINIMA;
        this.#apri();
    }

    #suVisibilita() {
        if (!this.#visibile()) {
            this.#ferma('nascosta');
            this.#timer.nascosta = setTimeout(() => this.#chiudiNascosta(), CHIUSURA_NASCOSTA);
            return;
        }
        this.#ferma('nascosta');
        // Con il flusso attivo i segnali sono arrivati anche in secondo piano: si recuperano solo le letture non
        // riuscite. Senza flusso la riapertura riallinea tutte le viste al suo pronto.
        if (this.#attivo) this.#recuperaAlRitorno();
        else this.#riapri();
    }

    #chiudiNascosta() {
        this.#timer.nascosta = null;
        this.#chiudi();
        this.#ferma('tentativo');
        this.#ferma('giu');
        this.#ferma('ripiego');
    }

    /** Ritorno dalla cache del browser: il flusso di prima non c'è più. */
    #suRipristino(evento) {
        if (!evento.persisted) return;
        this.#chiudi();
        this.#riapri();
    }

    /** Rilegge tutte le viste e, se il flusso è giù, prova subito a riaprirlo: è il pulsante «Ricarica». */
    ricarica() {
        for (const iscrizione of this.#iscrizioni) iscrizione.chiesta = iscrizione.riallinea;
        this.#riallinea();
        if (!this.#attivo && !this.#terminato) {
            this.#chiudi();
            this.#riapri();
        }
    }

    /**
     * Iscrive una vista agli argomenti dei dati che mostra.
     *
     * @param {string | string[]} argomenti uno o più di {@link ARGOMENTI}
     * @param {(occasione: {chiesta: boolean, segnale: boolean, automatica: boolean,
     *     collegato: () => boolean}) => unknown} aggiorna rilettura della vista; per un segnale sulla sua risorsa
     *     e a ogni riallineamento. {@code chiesta} vale true quando l'ha chiesta chi usa la pagina con
     *     «Ricarica»; altrimenti {@code automatica} è true e la vista la passa alle sue chiamate all'API, che così
     *     non contano come attività dell'utente. {@code segnale} vale true se il server ha segnalato un
     *     cambiamento dei suoi dati; altrimenti è un riallineamento e i dati possono essere gli stessi.
     *     {@code collegato()} dice se il flusso è attivo nel momento in cui la vista lo chiede: false nel
     *     ripiego, anche per una lettura partita prima di {@code sostituito}.
     * @param {{id?: string | null, alRitorno?: boolean, primaLettura?: boolean | Function,
     *     riallinea?: boolean}} [opzioni] con {@code id} la vista segue solo quella risorsa (il dettaglio aperto); con {@code alRitorno} si rilegge anche a ogni
     *     ritorno sulla scheda del browser; con {@code primaLettura} la prima lettura della vista la fanno gli
     *     aggiornamenti, al primo {@code pronto}: {@code true} usa {@code aggiorna}, una funzione la sostituisce per
     *     quella sola volta; con {@code riallinea} a false la vista rilegge solo dopo un segnale, perché un'altra
     *     sua iscrizione, che legge gli stessi dati, fa già i riallineamenti
     * @returns {() => void} funzione che toglie l'iscrizione
     */
    iscrivi(argomenti, aggiorna, { id = null, alRitorno = false, primaLettura = false, riallinea = true } = {}) {
        const elenco = [argomenti].flat();
        const ignoti = elenco.filter(argomento => !ARGOMENTI.includes(argomento));
        if (ignoti.length || !elenco.length) throw new TypeError('Argomenti sconosciuti: ' + ignoti.join(', '));
        const iscrizione = {
            argomenti: new Set(elenco), aggiorna, id, attesa: null, inCorso: null, daRipetere: false,
            chiesta: false, segnalata: false, fallita: false, alRitorno, riallinea,
            prima: primaLettura === true ? aggiorna : primaLettura || null, primaDaFare: null, attesaPrima: null
        };
        this.#iscrizioni.add(iscrizione);
        if (iscrizione.prima) this.#attendiPrimaLettura(iscrizione);
        return () => {
            this.#iscrizioni.delete(iscrizione);
            clearTimeout(iscrizione.attesa);
            clearTimeout(iscrizione.attesaPrima);
            iscrizione.attesa = null;
        };
    }

    /** Apre il flusso e collega visibilità della scheda e avviso della testata; chiamarlo di nuovo non fa nulla. */
    avvia() {
        const documento = this.documento;
        if (this.#avviati || !documento) return;
        this.#avviati = true;
        this.#avviso = documento.querySelector?.('[data-aggiornamenti-fermi]') ?? null;
        this.#annuncio = documento.querySelector?.('[data-aggiornamenti-annuncio]') ?? null;
        this.#avviso?.querySelector('[data-aggiornamenti-ricarica]')?.addEventListener('click', () => this.ricarica());
        documento.addEventListener('visibilitychange', () => this.#suVisibilita());
        documento.defaultView?.addEventListener('pageshow', evento => this.#suRipristino(evento));
        this.#apri();
    }

    /**
     * Una vista ha novità che non può mostrare senza togliere qualcosa a chi la usa, come una pagina da ricaricare
     * mentre si scrive: la testata mostra «Non aggiornato» con «Ricarica».
     */
    segnalaIndietro() {
        if (this.#terminato) return;
        this.#indietro = true;
        this.#mostraAvviso();
    }
}

/**
 * Crea gli aggiornamenti di una pagina. Le dipendenze si sostituiscono nei test.
 *
 * @param {object} [dipendenze]
 * @param {Document} [dipendenze.documento] pagina di cui seguire la visibilità e dove sta l'avviso
 * @param {(percorso: string) => EventSource} [dipendenze.apri] apertura del flusso
 * @param {(opzioni: {automatica: boolean}) => Promise<unknown>} [dipendenze.verifica] lettura leggera che dice se la
 *     sessione c'è ancora
 * @param {() => number} [dipendenze.casuale] parte casuale dell'attesa tra due tentativi
 * @returns {{iscrivi: Function, avvia: Function, ricarica: Function, segnalaIndietro: Function}}
 */
export function creaAggiornamenti({
    documento = globalThis.document,
    apri = percorso => new EventSource(percorso),
    verifica = opzioni => api('/api/notifiche/non-lette', opzioni),
    casuale = Math.random
} = {}) {
    const aggiornamenti = new Aggiornamenti({ documento, apri, verifica, casuale });
    return {
        iscrivi: (argomenti, aggiorna, opzioni) => aggiornamenti.iscrivi(argomenti, aggiorna, opzioni),
        avvia: () => aggiornamenti.avvia(),
        ricarica: () => aggiornamenti.ricarica(),
        segnalaIndietro: () => aggiornamenti.segnalaIndietro()
    };
}

let dellaPagina;

function aggiornamentiDellaPagina() {
    dellaPagina ??= creaAggiornamenti();
    return dellaPagina;
}

/**
 * Iscrive una vista della pagina agli aggiornamenti automatici; vedi {@link creaAggiornamenti}.
 *
 * @param {string | string[]} argomenti uno o più di {@link ARGOMENTI}
 * @param {(occasione: {chiesta: boolean, segnale: boolean, automatica: boolean, collegato: () => boolean})
 *     => unknown} aggiorna rilettura della vista; {@code chiesta} se l'ha chiesta chi usa la pagina con «Ricarica»,
 *     altrimenti {@code automatica} da passare alle chiamate all'API; {@code segnale} se il server ha segnalato un
 *     cambiamento, non per un riallineamento; {@code collegato()} se il flusso è attivo in quel momento
 * @param {{id?: string | null, alRitorno?: boolean, primaLettura?: boolean | Function}} [opzioni] la risorsa
 *     seguita, per il dettaglio aperto; se la vista si rilegge a ogni ritorno sulla scheda del browser; se la prima
 *     lettura la fanno gli aggiornamenti, al primo {@code pronto}
 * @returns {() => void} funzione che toglie l'iscrizione
 */
export function iscrivi(argomenti, aggiorna, opzioni) {
    return aggiornamentiDellaPagina().iscrivi(argomenti, aggiorna, opzioni);
}

/**
 * Iscrive una vista che lascia agli aggiornamenti anche la sua prima lettura e aspetta che finisca.
 *
 * @param {typeof iscrivi} segui iscrizione agli aggiornamenti
 * @param {string | string[]} argomenti uno o più di {@link ARGOMENTI}
 * @param {Function} aggiorna rilettura della vista
 * @param {Function} leggi prima lettura della vista, che mostra i suoi errori
 * @param {object} [opzioni] le altre opzioni di {@link iscrivi}
 * @returns {Promise<void>} si risolve quando la prima lettura è finita, riuscita o no
 */
export function iscriviELeggi(segui, argomenti, aggiorna, leggi, opzioni = {}) {
    return new Promise(finita => {
        segui(argomenti, aggiorna, {
            ...opzioni,
            primaLettura: async occasione => {
                try {
                    return await leggi(occasione);
                } finally {
                    finita();
                }
            }
        });
    });
}

/** Mostra «Non aggiornato» per novità che una vista non può mostrare da sola; vedi {@link creaAggiornamenti}. */
export function segnalaIndietro() {
    aggiornamentiDellaPagina().segnalaIndietro();
}

/** Apre il flusso della pagina; lo chiama la testata dell'area riservata. */
export function avviaAggiornamenti() {
    aggiornamentiDellaPagina().avvia();
}

/**
 * Rilettura automatica di un modulo che non deve mai perdere quello che si scrive. Un segnale arrivato con il modulo
 * in uso (un campo con il fuoco, un salvataggio in corso, una risposta arrivata mentre si cominciava a scrivere) resta
 * in attesa e si recupera appena il modulo torna fermo: all'uscita del fuoco dal modulo o con {@code riprova}. Una
 * sola lettura alla volta; un segnale arrivato durante la lettura ne chiede un'altra alla fine. Un salvataggio annulla
 * la lettura in corso: la sua risposta, partita prima della scrittura, non torna mai sopra il valore salvato.
 *
 * @param {HTMLFormElement} modulo
 * @param {{fermo: (fuocoUscito?: boolean) => boolean,
 *     leggi: (opzioni: {automatica: boolean, signal: AbortSignal}) => Promise<unknown>,
 *     mostra: (letto: unknown) => void}} azioni {@code fermo(true)} non guarda il fuoco, che sta già uscendo
 * @returns {{segnala: (occasione?: {automatica?: boolean}) => Promise<void>, salva: () => void,
 *     riprova: () => Promise<void>}} {@code segnala} va agli aggiornamenti; {@code salva} a chi comincia a scrivere sul
 *     server, prima della richiesta; {@code riprova} a chi libera il modulo, alla fine del salvataggio
 */
export function rileggiAModuloFermo(modulo, { fermo, leggi, mostra }) {
    const letture = new LetturaRecente();
    let inAttesa = false;
    let inLettura = false;
    const rileggi = async ({ automatica = true, fuocoUscito = false } = {}) => {
        inAttesa = true;
        if (inLettura || !fermo(fuocoUscito)) return;
        inAttesa = false;
        inLettura = true;
        const lettura = letture.avvia();
        let letto;
        try {
            letto = await leggi({ automatica, signal: lettura.signal });
        } catch (causa) {
            inAttesa = true;
            if (!annullata(causa) && lettura.attuale()) throw causa;
        } finally {
            inLettura = false;
        }
        if (!lettura.attuale()) inAttesa = true;
        // La risposta arriva dopo: se nel frattempo si è cominciato a scrivere, vince quello che si scrive.
        else if (letto && fermo()) mostra(letto);
        else if (letto) inAttesa = true;
        if (inAttesa) await rileggi();
    };
    modulo.addEventListener('focusout', evento => {
        if (!inAttesa || modulo.contains(evento.relatedTarget)) return undefined;
        // Una lettura fallita resta in attesa: la riprende il prossimo segnale o la prossima uscita dal modulo.
        return rileggi({ fuocoUscito: true }).catch(() => {});
    });
    return {
        segnala: ({ automatica = true } = {}) => rileggi({ automatica }),
        salva: () => letture.annulla(),
        riprova: () => (inAttesa ? rileggi().catch(() => {}) : Promise.resolve())
    };
}
