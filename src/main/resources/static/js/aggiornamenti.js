import { api } from './area-client.js';
import { annullata } from './lettura-recente.js';
import { registraErrore } from './registro-errori.js';

/**
 * Aggiornamenti automatici della pagina (#441). Un solo flusso {@code /api/eventi} per scheda porta i segnali del
 * server, che dicono solo cosa rileggere; le viste si iscrivono agli argomenti che mostrano e rileggono con le loro API.
 *
 * <p>Il flusso resta aperto solo nella scheda visibile: si chiude dopo un minuto nascosta e si riapre al ritorno. A ogni
 * {@code pronto}, la prima apertura e ogni riconnessione, ogni vista si riallinea una volta, perché può aver letto i
 * suoi dati prima che il server la seguisse: così si chiude qualunque buco. Al ritorno alla scheda con il flusso
 * ancora aperto i segnali non sono andati persi: si rileggono solo le viste la cui ultima lettura non è riuscita e
 * quelle che chiedono di rileggersi a ogni ritorno, come la Coda del Banco che registra la sua apertura. Se il
 * flusso resta giù, le viste rileggono ogni minuto e la testata mostra «Non aggiornato» con «Ricarica».
 * Con la sessione terminata (401) tutto si ferma: la prossima azione dell'utente mostra il messaggio di sempre.</p>
 */

/** Flusso degli aggiornamenti della sessione. */
export const PERCORSO_EVENTI = '/api/eventi';
/** Argomenti dei segnali del server: ogni vista si iscrive a quelli dei dati che mostra. */
export const ARGOMENTI = Object.freeze(['richieste', 'contatti', 'notifiche', 'comunicazioni']);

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

/**
 * Crea gli aggiornamenti di una pagina. Le dipendenze si sostituiscono nei test.
 *
 * @param {object} [dipendenze]
 * @param {Document} [dipendenze.documento] pagina di cui seguire la visibilità e dove sta l'avviso
 * @param {(percorso: string) => EventSource} [dipendenze.apri] apertura del flusso
 * @param {(opzioni: {automatica: boolean}) => Promise<unknown>} [dipendenze.verifica] lettura leggera che dice se la
 *     sessione c'è ancora
 * @param {() => number} [dipendenze.casuale] parte casuale dell'attesa tra due tentativi
 */
export function creaAggiornamenti({
    documento = globalThis.document,
    apri: creaFlusso = percorso => new EventSource(percorso),
    verifica = opzioni => api('/api/notifiche/non-lette', opzioni),
    casuale = Math.random
} = {}) {
    const iscrizioni = new Set();
    const timer = { guardia: null, tentativo: null, nascosta: null, giu: null, ripiego: null };
    let flusso = null;
    let attivo = false;
    let terminato = false;
    let avviati = false;
    let attesa = ATTESA_MINIMA;
    let avviso = null;
    let annuncio = null;
    /** Flusso giù da abbastanza tempo: le viste rileggono ogni minuto. */
    let fermo = false;
    /** Una vista ha novità che non può mostrare da sola finché chi la usa non sceglie «Ricarica». */
    let indietro = false;

    const visibile = () => documento?.visibilityState !== 'hidden';
    const ferma = nome => {
        clearTimeout(timer[nome]);
        clearInterval(timer[nome]);
        timer[nome] = null;
    };

    /** Rilegge la vista dopo l'accorpamento; una lettura in corso ne fa partire un'altra subito dopo. */
    function programma(iscrizione) {
        if (iscrizione.attesa || !iscrizioni.has(iscrizione)) return;
        iscrizione.attesa = setTimeout(() => {
            iscrizione.attesa = null;
            void esegui(iscrizione);
        }, ACCORPAMENTO);
    }

    /** Dice se il flusso è attivo adesso: una lettura lo chiede quando decide, non quando parte. */
    const collegato = () => attivo;

    function esegui(iscrizione) {
        if (iscrizione.inCorso) {
            iscrizione.daRipetere = true;
            return iscrizione.inCorso;
        }
        iscrizione.inCorso = (async () => {
            do {
                iscrizione.daRipetere = false;
                const { chiesta, segnalata: segnale } = iscrizione;
                iscrizione.chiesta = false;
                iscrizione.segnalata = false;
                try {
                    // Solo la rilettura chiesta con «Ricarica» è attività di chi usa la pagina.
                    await iscrizione.aggiorna({ chiesta, segnale, automatica: !chiesta, collegato });
                    iscrizione.fallita = false;
                } catch (causa) {
                    // Una lettura annullata da una più recente non è un errore: quella nuova porta i dati.
                    if (annullata(causa)) continue;
                    iscrizione.fallita = true;
                    registraErrore('Aggiornamento automatico non riuscito', causa);
                }
            } while (iscrizione.daRipetere && iscrizioni.has(iscrizione));
        })().finally(() => { iscrizione.inCorso = null; });
        return iscrizione.inCorso;
    }

    function recapita(argomento, id) {
        for (const iscrizione of iscrizioni) {
            const perId = iscrizione.id == null || id == null || iscrizione.id === id;
            if (!iscrizione.argomenti.has(argomento) || !perId) continue;
            iscrizione.segnalata = true;
            programma(iscrizione);
        }
    }

    /** Ogni vista si riallinea una volta, insieme alle riletture già in attesa. */
    function riallinea() {
        for (const iscrizione of iscrizioni) programma(iscrizione);
    }

    /** Si rileggono le viste la cui ultima lettura automatica non è riuscita e quelle da rileggere a ogni ritorno. */
    function recuperaAlRitorno() {
        for (const iscrizione of iscrizioni) {
            if (iscrizione.fallita || iscrizione.alRitorno) programma(iscrizione);
        }
    }

    /**
     * Mostra o toglie «Non aggiornato»: con il flusso giù o con novità che una vista non può mostrare da sola. I lettori
     * di schermo sentono quando la pagina smette e torna ad aggiornarsi. «Ricarica» sparisce con l'avviso: chi l'ha
     * usato con la tastiera riparte dal contenuto della pagina invece di perdere il focus.
     */
    function mostraAvviso() {
        const mostra = fermo || indietro;
        if (!avviso || avviso.hidden === !mostra) return;
        const focusNellAvviso = !mostra && Boolean(avviso.contains?.(documento.activeElement));
        avviso.hidden = !mostra;
        if (annuncio) {
            // A sessione finita la pagina non riprende: il server porterà all'accesso.
            const ripresa = terminato ? '' : ANNUNCIO_RIPRESI;
            annuncio.textContent = mostra ? (indietro ? ANNUNCIO_INDIETRO : ANNUNCIO_FERMI) : ripresa;
        }
        if (focusNellAvviso) documento.getElementById?.('contenuto')?.focus({ preventScroll: true });
    }

    function armaGuardia() {
        ferma('guardia');
        timer.guardia = setTimeout(() => {
            chiudi();
            apri();
        }, GUARDIA);
    }

    function apri() {
        if (terminato || flusso || !visibile()) return;
        const aperto = creaFlusso(PERCORSO_EVENTI);
        flusso = aperto;
        const seAttuale = gestore => evento => {
            if (flusso === aperto) gestore(evento);
        };
        aperto.addEventListener('pronto', seAttuale(suPronto));
        aperto.addEventListener('battito', seAttuale(armaGuardia));
        for (const argomento of ARGOMENTI) {
            aperto.addEventListener(argomento, seAttuale(evento => {
                armaGuardia();
                recapita(argomento, risorsa(evento));
            }));
        }
        aperto.addEventListener('sostituito', seAttuale(suSostituito));
        aperto.addEventListener('error', seAttuale(suErrore));
        armaGuardia();
        segnaGiu();
    }

    function chiudi() {
        flusso?.close();
        flusso = null;
        attivo = false;
        ferma('guardia');
    }

    /**
     * Il server segue la scheda da qui in poi: ogni vista si riallinea, perché le sue letture, anche quelle fatte
     * mentre il flusso si apriva o si riconnetteva, possono non vedere i cambiamenti avvenuti prima di questo momento.
     */
    function suPronto() {
        attivo = true;
        attesa = ATTESA_MINIMA;
        armaGuardia();
        ferma('giu');
        ferma('ripiego');
        fermo = false;
        mostraAvviso();
        riallinea();
    }

    /**
     * Il server ha chiuso questo flusso per uno più recente della stessa sessione o dello stesso account (#440): non
     * si riapre da solo. La scheda passa subito al ripiego e riapre il flusso quando torna in primo piano o con
     * «Ricarica».
     */
    function suSostituito() {
        chiudi();
        avviaRipiego();
    }

    /**
     * Un calo di rete lascia il flusso in riconnessione: ci pensa il browser e il {@code pronto} successivo
     * riallinea. Un errore HTTP (401, 502 durante un rilascio, 503 oltre i limiti) lo chiude: si riprova con attesa
     * crescente, dopo aver controllato che la sessione ci sia ancora.
     */
    function suErrore() {
        attivo = false;
        if (flusso.readyState === CHIUSO) {
            chiudi();
            pianificaTentativo();
        }
        segnaGiu();
    }

    function pianificaTentativo() {
        ferma('tentativo');
        const ritardo = attesa / 2 + casuale() * attesa / 2;
        attesa = Math.min(attesa * 2, ATTESA_MASSIMA);
        timer.tentativo = setTimeout(tenta, ritardo);
    }

    async function tenta() {
        timer.tentativo = null;
        if (terminato || flusso || !visibile()) return;
        try {
            await verifica({ automatica: true });
        } catch (causa) {
            if (causa?.stato === 401) termina();
            else pianificaTentativo();
            return;
        }
        apri();
    }

    function segnaGiu() {
        if (attivo || timer.giu || timer.ripiego || terminato) return;
        timer.giu = setTimeout(avviaRipiego, RIPIEGO_DOPO);
    }

    function avviaRipiego() {
        ferma('giu');
        if (terminato || timer.ripiego) return;
        fermo = true;
        mostraAvviso();
        riallinea();
        timer.ripiego = setInterval(() => {
            if (visibile()) riallinea();
        }, RIPIEGO_OGNI);
    }

    function termina() {
        terminato = true;
        chiudi();
        for (const nome of Object.keys(timer)) ferma(nome);
        fermo = false;
        indietro = false;
        mostraAvviso();
    }

    /** Riapre subito un flusso chiuso, senza aspettare il prossimo tentativo. */
    function riapri() {
        if (terminato || flusso) return;
        ferma('tentativo');
        attesa = ATTESA_MINIMA;
        apri();
    }

    function suVisibilita() {
        if (!visibile()) {
            ferma('nascosta');
            timer.nascosta = setTimeout(() => {
                timer.nascosta = null;
                chiudi();
                ferma('tentativo');
                ferma('giu');
                ferma('ripiego');
            }, CHIUSURA_NASCOSTA);
            return;
        }
        ferma('nascosta');
        // Con il flusso attivo i segnali sono arrivati anche in secondo piano: si recuperano solo le letture non
        // riuscite. Senza flusso la riapertura riallinea tutte le viste al suo pronto.
        if (attivo) recuperaAlRitorno();
        else riapri();
    }

    /** Ritorno dalla cache del browser: il flusso di prima non c'è più. */
    function suRipristino(evento) {
        if (!evento.persisted) return;
        chiudi();
        riapri();
    }

    function ricarica() {
        for (const iscrizione of iscrizioni) iscrizione.chiesta = true;
        riallinea();
        if (!attivo && !terminato) {
            chiudi();
            riapri();
        }
    }

    return {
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
         * @param {{id?: string | null, alRitorno?: boolean}} [opzioni] con {@code id} la vista segue solo quella risorsa
         *     (il dettaglio aperto); con {@code alRitorno} si rilegge anche a ogni ritorno sulla scheda del browser
         * @returns {() => void} funzione che toglie l'iscrizione
         */
        iscrivi(argomenti, aggiorna, { id = null, alRitorno = false } = {}) {
            const elenco = [argomenti].flat();
            const ignoti = elenco.filter(argomento => !ARGOMENTI.includes(argomento));
            if (ignoti.length || !elenco.length) throw new TypeError('Argomenti sconosciuti: ' + ignoti.join(', '));
            const iscrizione = {
                argomenti: new Set(elenco), aggiorna, id, attesa: null, inCorso: null, daRipetere: false,
                chiesta: false, segnalata: false, fallita: false, alRitorno
            };
            iscrizioni.add(iscrizione);
            return () => {
                iscrizioni.delete(iscrizione);
                clearTimeout(iscrizione.attesa);
                iscrizione.attesa = null;
            };
        },

        /** Apre il flusso e collega visibilità della scheda e avviso della testata; chiamarlo di nuovo non fa nulla. */
        avvia() {
            if (avviati || !documento) return;
            avviati = true;
            avviso = documento.querySelector?.('[data-aggiornamenti-fermi]') ?? null;
            annuncio = documento.querySelector?.('[data-aggiornamenti-annuncio]') ?? null;
            avviso?.querySelector('[data-aggiornamenti-ricarica]')?.addEventListener('click', ricarica);
            documento.addEventListener('visibilitychange', suVisibilita);
            documento.defaultView?.addEventListener('pageshow', suRipristino);
            apri();
        },

        /** Rilegge tutte le viste e, se il flusso è giù, prova subito a riaprirlo: è il pulsante «Ricarica». */
        ricarica,

        /**
         * Una vista ha novità che non può mostrare senza togliere qualcosa a chi la usa, come una pagina da ricaricare
         * mentre si scrive: la testata mostra «Non aggiornato» con «Ricarica».
         */
        segnalaIndietro() {
            if (terminato) return;
            indietro = true;
            mostraAvviso();
        }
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
 * @param {{id?: string | null, alRitorno?: boolean}} [opzioni] la risorsa seguita, per il dettaglio aperto; se la
 *     vista si rilegge a ogni ritorno sulla scheda del browser
 * @returns {() => void} funzione che toglie l'iscrizione
 */
export function iscrivi(argomenti, aggiorna, opzioni) {
    return aggiornamentiDellaPagina().iscrivi(argomenti, aggiorna, opzioni);
}

/** Mostra «Non aggiornato» per novità che una vista non può mostrare da sola; vedi {@link creaAggiornamenti}. */
export function segnalaIndietro() {
    aggiornamentiDellaPagina().segnalaIndietro();
}

/** Apre il flusso della pagina; lo chiama la testata dell'area riservata. */
export function avviaAggiornamenti() {
    aggiornamentiDellaPagina().avvia();
}
