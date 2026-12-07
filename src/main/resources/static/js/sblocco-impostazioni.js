/**
 * Sblocco delle impostazioni del Banco con la password delle impostazioni o, se l'account ne ha una, con una passkey.
 *
 * Le impostazioni bloccate restano nascoste dietro il pannello di sblocco; dopo lo sblocco i moduli delle impostazioni
 * ricevono {@link EVENTI.IMPOSTAZIONI_SBLOCCATE} e leggono i dati. Il server le richiude dopo un periodo senza attività
 * e la pagina se ne accorge da sola: allo scadere indicato dal server, al primo 403 con il codice delle impostazioni
 * bloccate, al ritorno alla sezione o alla scheda del browser. Alla scadenza confermata dal server la vista si richiude
 * anche senza rete o con una lettura che non risponde; con la sessione terminata (401) propone di accedere di nuovo.
 * Risposte e 403 di richieste partite prima di un blocco o di un nuovo sblocco non toccano la vista. Scrivere o cliccare nelle impostazioni
 * conta come attività anche senza salvare. Il pannello nasconde le impostazioni senza toglierle, così quello che non era salvato resta lì
 * dopo il nuovo sblocco.
 * Senza protezione configurata il pannello non c'è e questo modulo non fa nulla.
 */
import { api, ErroreHttp, ultimaRichiesta } from './area-client.js';
import { EVENTI, ascolta, pubblica } from './eventi-area.js';
import { messaggioErrore, mostraEsito } from './esiti-form.js';
import { passkeySupportate } from './passkey.js';
import { messaggioSbloccoPasskey, offrePasskey, sbloccaConPasskey } from './sblocco-passkey.js';

const URL_SBLOCCO = '/api/impostazioni/sblocco';
/** Al più un segnale di attività al minuto: basta a tenere aperto uno sblocco di qualche minuto. */
const INTERVALLO_ATTIVITA_MS = 60_000;
/** Il controllo della scadenza parte poco dopo l'istante indicato dal server, mai prima di qualche secondo. */
const MARGINE_SCADENZA_MS = 1_000;
const ATTESA_MINIMA_MS = 5_000;
/** Senza risposta dal server il controllo si ripete, ma mai oltre la scadenza confermata. */
const RIPROVA_SCADENZA_MS = 30_000;
/** Una lettura dello stato senza risposta entro questo margine oltre la scadenza confermata vale come non riuscita. */
const LIMITE_LETTURA_MS = 5_000;
/** Lettura propria dello stato: una già in corso potrebbe essere partita prima dell'ultimo sblocco o blocco. */
const LETTURA_FRESCA = Object.freeze({ headers: { 'Cache-Control': 'no-cache' } });
const MESSAGGI = Object.freeze({
    vuota: 'Scrivi la password delle impostazioni.',
    verifica: 'Verifica in corso…',
    passkey: 'Conferma con il dispositivo…',
    richiuse: minuti => `Le impostazioni si sono richiuse dopo ${minuti} minuti senza attività. `
        + 'Quello che non hai salvato è ancora qui: sbloccale per continuare.',
    bloccate: 'Hai richiuso le impostazioni.',
    bloccoNonRiuscito: 'Le impostazioni non si sono richiuse: il server non ha confermato. Riprova con «Blocca ora».',
    sbloccate: 'Impostazioni sbloccate.'
});

// Sessione terminata e troppi tentativi hanno già un testo chiaro per stato; per il resto vale quello del server.
const STATI_CON_TESTO_PROPRIO = new Set([401, 429]);

const sessioneTerminata = causa => causa instanceof ErroreHttp && causa.stato === 401;

/** Messaggio di un errore dello sblocco: quello del server sulla password, altrimenti quello generale. */
export function messaggioSblocco(causa) {
    if (!(causa instanceof ErroreHttp)) return messaggioErrore(causa);
    if (STATI_CON_TESTO_PROPRIO.has(causa.stato)) return causa.message;
    return causa.campi?.password || causa.messaggioServer || causa.message;
}

/**
 * Attesa prima di controllare se lo sblocco è scaduto.
 *
 * @param {{secondiRimanenti?: number}} stato stato dello sblocco dal server
 * @returns {number} millisecondi
 */
export function attesaScadenza(stato) {
    return attesaPer(millisecondiRimanenti(stato));
}

function attesaPer(millisecondi) {
    return Math.max(millisecondi + MARGINE_SCADENZA_MS, ATTESA_MINIMA_MS);
}

function millisecondiRimanenti(stato) {
    const secondi = Number(stato?.secondiRimanenti);
    return Number.isFinite(secondi) && secondi > 0 ? secondi * 1000 : 0;
}

/** Istante della scadenza scritto dal server, in millisecondi (le cifre oltre i millesimi non contano); NaN se manca. */
function istanteScadenza(stato) {
    return Date.parse(String(stato?.scadenza ?? '').replace(/(\.\d{3})\d+/, '$1'));
}

/**
 * Collega il pannello di sblocco della pagina.
 *
 * @param {Document} [documento] pagina con il pannello
 * @returns {boolean} se la protezione è attiva
 */
export function collegaSbloccoImpostazioni(documento = globalThis.document) {
    const pannello = documento?.querySelector('[data-sblocco-impostazioni]');
    const contenuto = documento?.querySelector('[data-impostazioni-contenuto]');
    if (!pannello || !contenuto) return false;

    const parte = nome => pannello.querySelector(`[data-sblocco-${nome}]`);
    const attivo = documento.querySelector('[data-sblocco-attivo]');
    const sezione = pannello.closest('.area-panel');
    const titolo = pannello.querySelector('h2');
    const form = parte('form');
    const campo = form.elements.password;
    const conferma = form.querySelector('button[type="submit"]');
    const esito = parte('esito');
    const conPasskey = parte('passkey');
    const usaPasskey = parte('usa-passkey');
    const blocca = attivo?.querySelector('[data-sblocco-blocca]');
    const annuncio = attivo?.querySelector('[data-sblocco-annuncio]');
    const erroreBlocco = attivo?.querySelector('[data-sblocco-errore-blocco]');
    const aiutoCampo = campo.getAttribute('aria-describedby');
    const minuti = pannello.dataset.minuti || '15';
    let occupato = false;
    let ultimaAttivita = 0;
    let timerScadenza = null;
    // Ogni sblocco e ogni blocco apre un giro nuovo: le risposte chieste in un giro passato non toccano la vista.
    let giro = 0;
    // Quando scade lo sblocco, sull'orologio della pagina, secondo l'ultima risposta del server.
    let scadenzaConfermata = 0;
    // Ultima richiesta partita prima dello sblocco attuale: un suo 403 riguarda uno sblocco che non c'è più.
    let ultimaPrimaDelloSblocco = 0;
    // Scadenza più lontana confermata dal server nel giro attuale, sul suo orologio. Lo sblocco si rinnova e non si
    // accorcia, ma il server può elaborare le richieste, e le risposte possono arrivare, in un ordine diverso da quello
    // di partenza: uno stato con una scadenza più vicina è più vecchio e non anticipa il controllo. Con la stessa
    // scadenza resta il termine già calcolato: i secondi di una risposta arrivata dopo possono essere più vecchi.
    let scadenzaServer = Number.NEGATIVE_INFINITY;
    // Messaggio del 403 che ha richiuso le impostazioni e controllo su cui si stava lavorando, da riprendere.
    let messaggioRichiuse = '';
    let daRiprendere = null;
    // Un pulsante disattivato durante il salvataggio perde il fuoco: si ricorda l'ultimo controllo che lo aveva.
    let ultimoFocus = null;

    /** Un campo errato è descritto anche dall'esito, così chi usa un lettore di schermo sente l'errore sul campo. */
    const segnaCampo = errato => {
        if (errato) {
            campo.setAttribute('aria-invalid', 'true');
            campo.setAttribute('aria-describedby', `${aiutoCampo} ${esito.id}`);
        } else {
            campo.removeAttribute('aria-invalid');
            campo.setAttribute('aria-describedby', aiutoCampo);
        }
    };

    /** Lo stato del server dice se l'account ha una passkey: il pannello offre solo i modi che può usare. */
    const aggiornaPasskey = stato => {
        if (conPasskey) conPasskey.hidden = !offrePasskey(stato);
    };

    /** Al ritorno del pannello si rilegge: chi ha appena aggiunto o tolto una passkey trova subito i modi giusti. */
    const rileggiPasskey = async () => {
        if (!conPasskey || !passkeySupportate()) return;
        const lettura = await leggiStato();
        if (lettura?.stato) aggiornaPasskey(lettura.stato);
    };

    const fermaControlloScadenza = () => {
        clearTimeout(timerScadenza);
        timerScadenza = null;
    };

    /**
     * Il controllo parte quando il server dice che lo sblocco scade; altre richieste possono averlo rinnovato. Solo uno
     * stato con una scadenza più lontana di quella già confermata la sposta, ma il controllo resta sempre armato.
     */
    const programmaControlloScadenza = stato => {
        fermaControlloScadenza();
        if (!stato?.protezioneAttiva || !stato.sbloccate || contenuto.hidden) return;
        const istante = istanteScadenza(stato);
        const conIstante = Number.isFinite(istante);
        if (!conIstante || istante > scadenzaServer) {
            if (conIstante) scadenzaServer = istante;
            scadenzaConfermata = Date.now() + millisecondiRimanenti(stato);
        }
        timerScadenza = setTimeout(controllaScadenza, attesaPer(scadenzaConfermata - Date.now()));
    };

    const mostraSbloccate = stato => {
        giro++;
        scadenzaServer = Number.NEGATIVE_INFINITY;
        ultimaPrimaDelloSblocco = ultimaRichiesta();
        form.reset();
        segnaCampo(false);
        mostraEsito(esito, '');
        mostraEsito(erroreBlocco, '');
        pannello.hidden = true;
        contenuto.hidden = false;
        if (attivo) attivo.hidden = false;
        ultimaAttivita = Date.now();
        // Gli esiti rimasti con il messaggio del blocco smentirebbero lo sblocco appena fatto.
        if (messaggioRichiuse) {
            for (const nodo of contenuto.querySelectorAll('.picus-esito')) {
                if (nodo.textContent.includes(messaggioRichiuse)) mostraEsito(nodo, '');
            }
            messaggioRichiuse = '';
        }
        if (annuncio) {
            annuncio.textContent = '';
            setTimeout(() => { annuncio.textContent = MESSAGGI.sbloccate; }, 100);
        }
        programmaControlloScadenza(stato);
        pubblica(EVENTI.IMPOSTAZIONI_SBLOCCATE, stato, documento);
    };

    /** Il controllo su cui si stava lavorando, se c'è ancora, altrimenti la scheda selezionata. */
    const riprendi = () => {
        const controllo = daRiprendere;
        daRiprendere = null;
        const visibile = controllo?.isConnected && contenuto.contains(controllo) && !controllo.closest('[hidden]')
            && !controllo.disabled;
        (visibile ? controllo : contenuto.querySelector('[role="tab"][aria-selected="true"]'))?.focus();
    };

    const mostraBloccate = (messaggio = '', opzioni = {}) => {
        const eranoAperte = !contenuto.hidden;
        giro++;
        fermaControlloScadenza();
        contenuto.hidden = true;
        if (attivo) attivo.hidden = true;
        if (annuncio) annuncio.textContent = '';
        mostraEsito(erroreBlocco, '');
        pannello.hidden = false;
        mostraEsito(esito, messaggio, opzioni);
        if (eranoAperte && sezione && !sezione.hidden) titolo.focus();
        if (!opzioni.mostraLogin) void rileggiPasskey();
    };

    /** Chiusura decisa dal server mentre si lavorava: si ricorda dove riprendere dopo il nuovo sblocco. */
    const richiudi = () => {
        if (contenuto.hidden) return;
        const attuale = documento.activeElement;
        daRiprendere = attuale && contenuto.contains(attuale) ? attuale : ultimoFocus;
        mostraBloccate(MESSAGGI.richiuse(minuti));
    };

    /** Sessione terminata: le impostazioni non si possono più usare, resta solo da accedere di nuovo. */
    const chiudiSessioneTerminata = causa => {
        daRiprendere = null;
        mostraBloccate(causa.message, { errore: true, mostraLogin: true });
    };

    /** Senza risposta si riprova; passata la scadenza confermata dal server la vista si richiude comunque. */
    const riprovaOChiudi = () => {
        const mancano = scadenzaConfermata - Date.now();
        if (mancano <= 0) {
            richiudi();
            return;
        }
        fermaControlloScadenza();
        timerScadenza = setTimeout(controllaScadenza, Math.min(RIPROVA_SCADENZA_MS, mancano + MARGINE_SCADENZA_MS));
    };

    /**
     * Rilegge lo stato senza rinnovare lo sblocco.
     *
     * @returns {Promise<{stato?: object, sessioneTerminata?: ErroreHttp} | null>} null se il server non risponde
     */
    const leggiStato = async () => {
        const lettura = api(URL_SBLOCCO, LETTURA_FRESCA)
            .then(stato => ({ stato }), causa => (sessioneTerminata(causa) ? { sessioneTerminata: causa } : null));
        // Una lettura che non finisce non tiene aperta la vista oltre la scadenza confermata.
        let timerLimite;
        const limite = new Promise(risolvi => {
            timerLimite = setTimeout(() => risolvi(null), Math.max(scadenzaConfermata - Date.now(), 0) + LIMITE_LETTURA_MS);
        });
        try {
            return await Promise.race([lettura, limite]);
        } finally {
            clearTimeout(timerLimite);
        }
    };

    /** Rilegge lo stato e richiude la vista se lo sblocco non vale più; altrimenti riprogramma il controllo. */
    async function controllaScadenza() {
        fermaControlloScadenza();
        if (contenuto.hidden) return;
        const giroLettura = giro;
        const lettura = await leggiStato();
        // Dopo un blocco o un nuovo sblocco la risposta riguarda uno sblocco che non c'è più.
        if (giroLettura !== giro) return;
        if (lettura === null) {
            riprovaOChiudi();
        } else if (lettura.sessioneTerminata) {
            chiudiSessioneTerminata(lettura.sessioneTerminata);
        } else if (lettura.stato.sbloccate) {
            programmaControlloScadenza(lettura.stato);
        } else {
            richiudi();
        }
    }

    /** Durante una conferma, con la password o con la passkey, nessuna delle due può ripartire. */
    const segnaOccupato = attivo => {
        occupato = attivo;
        conferma.disabled = attivo;
        if (usaPasskey) usaPasskey.disabled = attivo;
        if (attivo) pannello.setAttribute('aria-busy', 'true');
        else pannello.removeAttribute('aria-busy');
    };

    /** L'errore della password va sul campo; gli altri restano nell'esito, che prende il fuoco. */
    const mostraErroreSblocco = (causa, messaggio) => {
        mostraEsito(esito, messaggio, { errore: true, mostraLogin: causa?.stato === 401 });
        // 409: l'account non ha più passkey, o la protezione è spenta. Resta solo la password.
        if (causa?.stato === 409) aggiornaPasskey(null);
        if (causa?.campi?.password) {
            segnaCampo(true);
            campo.select();
            campo.focus();
        } else {
            esito.focus();
        }
    };

    /**
     * Conferma l'identità e, se il server sblocca, mostra le impostazioni.
     *
     * @param {() => Promise<object>} richiesta conferma da inviare, risolta con lo stato dello sblocco
     * @param {string} attesa messaggio mentre si attende
     * @param {(causa: unknown) => string} messaggio testo di una conferma non riuscita
     */
    async function sblocca(richiesta, attesa, messaggio) {
        if (occupato) return;
        segnaOccupato(true);
        mostraEsito(esito, attesa);
        try {
            mostraSbloccate(await richiesta());
            riprendi();
        } catch (causa) {
            mostraErroreSblocco(causa, messaggio(causa));
        } finally {
            segnaOccupato(false);
        }
    }

    const conPassword = password => () => api(`${URL_SBLOCCO}/password`, { method: 'POST', body: { password } });

    form.addEventListener('submit', event => {
        event.preventDefault();
        if (!campo.value.trim()) {
            segnaCampo(true);
            mostraEsito(esito, MESSAGGI.vuota, { errore: true });
            campo.focus();
            return;
        }
        void sblocca(conPassword(campo.value), MESSAGGI.verifica, messaggioSblocco);
    });
    campo.addEventListener('input', () => segnaCampo(false));
    usaPasskey?.addEventListener('click', () => {
        segnaCampo(false);
        void sblocca(sbloccaConPasskey, MESSAGGI.passkey, messaggioSbloccoPasskey);
    });

    // Le impostazioni si nascondono solo se il server conferma il blocco: altrimenti si dice che non è riuscito.
    blocca?.addEventListener('click', async () => {
        const giroBlocco = giro;
        blocca.disabled = true;
        mostraEsito(erroreBlocco, '');
        let confermato = false;
        let sessioneScaduta = null;
        let statoLetto = null;
        try {
            await api(URL_SBLOCCO, { method: 'DELETE' });
            confermato = true;
        } catch (causa) {
            const lettura = sessioneTerminata(causa) ? { sessioneTerminata: causa } : await leggiStato();
            sessioneScaduta = lettura?.sessioneTerminata ?? null;
            statoLetto = lettura?.stato ?? null;
            confermato = sessioneScaduta !== null || (statoLetto !== null && !statoLetto.sbloccate);
        } finally {
            blocca.disabled = false;
        }
        // Se intanto la vista si è già richiusa, resta il messaggio di quella chiusura.
        if (giroBlocco !== giro) return;
        if (!confermato) {
            // Lo stato appena letto può allungare la scadenza; il controllo, fermato da una lettura in corso, si riarma.
            if (statoLetto) programmaControlloScadenza(statoLetto);
            mostraEsito(erroreBlocco, MESSAGGI.bloccoNonRiuscito, { errore: true });
        } else if (sessioneScaduta) {
            chiudiSessioneTerminata(sessioneScaduta);
        } else {
            daRiprendere = null;
            mostraBloccate(MESSAGGI.bloccate);
        }
    });

    ascolta(EVENTI.IMPOSTAZIONI_BLOCCATE, dettaglio => {
        if (contenuto.hidden || Number(dettaglio?.richiesta) <= ultimaPrimaDelloSblocco) return;
        messaggioRichiuse = dettaglio?.messaggio ?? '';
        richiudi();
    }, { documento });

    // Il server conta come attività solo le richieste: chi scrive senza salvare segnala di esserci, al più una volta al minuto.
    const segnalaAttivita = () => {
        if (contenuto.hidden || Date.now() - ultimaAttivita < INTERVALLO_ATTIVITA_MS) return;
        ultimaAttivita = Date.now();
        const giroAttivita = giro;
        // Un 403 riporta il pannello tramite IMPOSTAZIONI_BLOCCATE, un 401 propone l'accesso; gli altri errori non
        // cambiano nulla. La risposta conta solo se nel frattempo non c'è stato un blocco o un nuovo sblocco.
        api(`${URL_SBLOCCO}/attivita`, { method: 'POST' }).then(stato => {
            if (giroAttivita === giro) programmaControlloScadenza(stato);
        }, causa => {
            if (giroAttivita === giro && sessioneTerminata(causa)) chiudiSessioneTerminata(causa);
        });
    };
    for (const evento of ['input', 'keydown', 'pointerdown']) {
        contenuto.addEventListener(evento, segnalaAttivita, { passive: true });
    }
    contenuto.addEventListener('focusin', event => { ultimoFocus = event.target; });

    // Tornando alla sezione o alla scheda del browser (dove i timer rallentano) si controlla subito lo sblocco.
    ascolta(EVENTI.SEZIONE_MOSTRATA, dettaglio => {
        if (dettaglio?.pannello === sezione) void controllaScadenza();
    }, { documento });
    documento.addEventListener?.('visibilitychange', () => {
        if (documento.visibilityState === 'visible') void controllaScadenza();
    });

    // Campo e pulsante nascono disattivati: senza questo script il modulo non può partire.
    campo.disabled = false;
    conferma.disabled = false;
    if (usaPasskey) usaPasskey.disabled = false;
    aggiornaPasskey({ passkey: pannello.dataset.passkey === 'true' });
    if (!contenuto.hidden) {
        ultimaAttivita = Date.now();
        // La pagina arriva già sbloccata con la scadenza del server: vale anche se la prima lettura non risponde.
        scadenzaConfermata = Date.now() + millisecondiRimanenti({ secondiRimanenti: pannello.dataset.secondi });
        pubblica(EVENTI.IMPOSTAZIONI_SBLOCCATE, null, documento);
        void controllaScadenza();
    }
    return true;
}
