/**
 * Sblocco delle impostazioni del Banco a ogni apertura, con la password delle impostazioni o, se l'account ne ha una,
 * con una passkey.
 *
 * Le impostazioni bloccate restano nascoste dietro il pannello di sblocco. Uno sblocco riuscito dà una chiave che vale
 * solo per questa apertura: resta in memoria e parte con le chiamate che la chiedono con {@code sblocco: true}
 * ({@link usaChiaveSblocco}), cioè quelle delle impostazioni e delle passkey dell'account; i moduli delle impostazioni
 * ricevono {@link EVENTI.IMPOSTAZIONI_SBLOCCATE} e leggono i dati. Uscendo dalla sezione, o dalla pagina,
 * la chiave si dimentica e il server la annulla: al ritorno si conferma di nuovo. Un 403 delle impostazioni bloccate
 * su una richiesta partita dopo lo sblocco (per esempio dopo uno sblocco in un'altra scheda) riporta il pannello;
 * il pannello nasconde le impostazioni senza toglierle, così quello che non era salvato resta lì dopo il nuovo sblocco.
 * Con la sessione terminata (401) propone di accedere di nuovo.
 * Senza protezione configurata il pannello non c'è e questo modulo non fa nulla.
 */
import { api, ErroreHttp, INTESTAZIONE_SBLOCCO, numeroUltimaRichiesta, usaChiaveSblocco } from './area-client.js';
import { collegaOcchio } from './campo-password.js';
import { EVENTI, ascolta, pubblica } from './eventi-area.js';
import { messaggioErrore, mostraEsito } from './esiti-form.js';
import { passkeySupportate } from './passkey.js';
import { messaggioSbloccoPasskey, offrePasskey, sbloccaConPasskey } from './sblocco-passkey.js';

const URL_SBLOCCO = '/api/impostazioni/sblocco';
const MESSAGGI = Object.freeze({
    vuota: 'Scrivi la password delle impostazioni.',
    verifica: 'Verifica in corso…',
    passkey: 'Conferma con il dispositivo…',
    richiuse: 'Le impostazioni si sono richiuse, per esempio perché le hai aperte in un’altra scheda. '
        + 'Quello che non hai salvato è ancora qui: conferma di nuovo che sei tu.'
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
 * Chiede al server di annullare una chiave. È una precauzione: senza risposta la chiave è comunque persa, perché
 * la pagina non la manda più. All'uscita dalla pagina la richiesta parte anche mentre la pagina si chiude.
 */
function annullaSulServer(chiave, uscita = false) {
    api(URL_SBLOCCO, { method: 'DELETE', headers: { [INTESTAZIONE_SBLOCCO]: chiave }, keepalive: uscita })
        .catch(() => undefined);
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
    const sezione = pannello.closest('.area-panel');
    const titolo = pannello.querySelector('h2');
    const form = parte('form');
    const campo = form.elements.password;
    const conferma = form.querySelector('button[type="submit"]');
    const esito = parte('esito');
    const usaPasskey = parte('usa-passkey');
    const occhio = form.querySelector('[data-occhio]');
    // Chiave dell'apertura in corso; null con le impostazioni bloccate.
    let chiave = null;
    let occupato = false;
    // Numero dell'apertura in corso: cresce a ogni uscita, così un tentativo partito prima non vale per la successiva.
    let apertura = 0;
    // Ultima richiesta partita prima dello sblocco attuale: un suo 403 riguarda un'apertura che non c'è più.
    let ultimaPrimaDelloSblocco = 0;
    // Messaggio del 403 che ha richiuso le impostazioni e controllo su cui si stava lavorando, da riprendere.
    let messaggioRichiuse = '';
    let daRiprendere = null;
    // Un pulsante disattivato durante il salvataggio perde il fuoco: si ricorda l'ultimo controllo che lo aveva.
    let ultimoFocus = null;

    /** Un campo errato è descritto anche dall'esito, così chi usa un lettore di schermo sente l'errore sul campo. */
    const segnaCampo = errato => {
        if (errato) {
            campo.setAttribute('aria-invalid', 'true');
            campo.setAttribute('aria-describedby', esito.id);
        } else {
            campo.removeAttribute('aria-invalid');
            campo.removeAttribute('aria-describedby');
        }
    };

    /** Il pannello offre la passkey solo se l'account ne ha una e il browser la sa usare. */
    const aggiornaPasskey = stato => {
        if (usaPasskey) usaPasskey.hidden = !offrePasskey(stato);
    };

    /** Al ritorno del pannello si rilegge: chi ha appena aggiunto o tolto una passkey trova subito i modi giusti. */
    const rileggiPasskey = async () => {
        if (!usaPasskey || !passkeySupportate()) return;
        try {
            aggiornaPasskey(await api(URL_SBLOCCO, { condividi: false }));
        } catch {
            // Senza risposta il pannello resta com'era: la password funziona comunque.
        }
    };

    /** Smette di mandare la chiave e la restituisce, per annullarla sul server. */
    const dimenticaChiave = () => {
        const dimenticata = chiave;
        chiave = null;
        usaChiaveSblocco(null);
        return dimenticata;
    };

    /** Il pannello prende il posto delle impostazioni, che restano nella pagina con quello che non era salvato. */
    const mostraPannello = () => {
        contenuto.hidden = true;
        pannello.hidden = false;
    };

    const pulisciModulo = () => {
        form.reset();
        segnaCampo(false);
        mostraEsito(esito, '');
    };

    const mostraSbloccate = nuova => {
        chiave = nuova;
        usaChiaveSblocco(nuova);
        ultimaPrimaDelloSblocco = numeroUltimaRichiesta();
        pulisciModulo();
        pannello.hidden = true;
        contenuto.hidden = false;
        // Gli esiti rimasti con il messaggio del blocco smentirebbero lo sblocco appena fatto.
        if (messaggioRichiuse) {
            for (const nodo of contenuto.querySelectorAll('.picus-esito')) {
                if (nodo.textContent.includes(messaggioRichiuse)) mostraEsito(nodo, '');
            }
            messaggioRichiuse = '';
        }
        pubblica(EVENTI.IMPOSTAZIONI_SBLOCCATE, null, documento);
    };

    /** Il controllo su cui si stava lavorando, se c'è ancora, altrimenti la scheda selezionata. */
    const riprendi = () => {
        const controllo = daRiprendere;
        daRiprendere = null;
        const visibile = controllo?.isConnected && contenuto.contains(controllo) && !controllo.closest('[hidden]')
            && !controllo.disabled;
        (visibile ? controllo : contenuto.querySelector('[role="tab"][aria-selected="true"]'))?.focus();
    };

    /** Durante una conferma, con la password o con la passkey, nessuna delle due può ripartire. */
    const segnaOccupato = attivo => {
        occupato = attivo;
        conferma.disabled = attivo;
        if (usaPasskey) usaPasskey.disabled = attivo;
        if (attivo) pannello.setAttribute('aria-busy', 'true');
        else pannello.removeAttribute('aria-busy');
    };

    /**
     * Uscita dalla sezione o dalla pagina: la prossima apertura chiede di nuovo la conferma. Un tentativo ancora in
     * corso appartiene all'apertura che si chiude: non tiene occupato il pannello e il suo esito non varrà più.
     */
    const esci = ({ uscitaDallaPagina = false } = {}) => {
        apertura += 1;
        daRiprendere = null;
        const dimenticata = dimenticaChiave();
        if (dimenticata) annullaSulServer(dimenticata, uscitaDallaPagina);
        segnaOccupato(false);
        mostraPannello();
        pulisciModulo();
    };

    /** Il server non accetta più la chiave: si conferma di nuovo, ripartendo da dove si lavorava. */
    const richiudi = messaggio => {
        if (contenuto.hidden) return;
        const attuale = documento.activeElement;
        daRiprendere = attuale && contenuto.contains(attuale) ? attuale : ultimoFocus;
        messaggioRichiuse = messaggio ?? '';
        dimenticaChiave();
        mostraPannello();
        mostraEsito(esito, MESSAGGI.richiuse);
        if (sezione && !sezione.hidden) titolo.focus();
        void rileggiPasskey();
    };

    /** L'errore della password va sul campo; gli altri restano nell'esito, che prende il fuoco. */
    const mostraErroreSblocco = (causa, messaggio) => {
        mostraEsito(esito, messaggio, { errore: true, mostraLogin: sessioneTerminata(causa) });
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
     * Conferma l'identità e, se il server sblocca, mostra le impostazioni. Il tentativo vale solo per l'apertura in cui
     * è partito: se intanto si è usciti dalla sezione o dalla pagina, anche tornando subito, la chiave ricevuta si
     * annulla e il pannello resta com'è, così le impostazioni non si aprono senza una conferma data in questa apertura.
     *
     * @param {() => Promise<{chiave: string}>} richiesta conferma da inviare, risolta con la chiave dell'apertura
     * @param {string} attesa messaggio mentre si attende
     * @param {(causa: unknown) => string} messaggio testo di una conferma non riuscita
     */
    async function sblocca(richiesta, attesa, messaggio) {
        if (occupato) return;
        const mia = apertura;
        const superato = () => mia !== apertura;
        segnaOccupato(true);
        mostraEsito(esito, attesa);
        try {
            const { chiave: nuova } = await richiesta();
            if (superato() || sezione?.hidden) {
                annullaSulServer(nuova);
                if (!superato()) pulisciModulo();
                return;
            }
            mostraSbloccate(nuova);
            riprendi();
        } catch (causa) {
            if (!superato()) mostraErroreSblocco(causa, messaggio(causa));
        } finally {
            if (!superato()) segnaOccupato(false);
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

    ascolta(EVENTI.IMPOSTAZIONI_BLOCCATE, dettaglio => {
        if (contenuto.hidden || Number(dettaglio?.richiesta) <= ultimaPrimaDelloSblocco) return;
        richiudi(dettaglio?.messaggio);
    }, { documento });
    contenuto.addEventListener('focusin', event => { ultimoFocus = event.target; });

    // Uscire dalla sezione richiude le impostazioni; tornarci rilegge se l'account ha una passkey.
    ascolta(EVENTI.SEZIONE_MOSTRATA, dettaglio => {
        if (dettaglio?.pannello !== sezione) esci();
        else if (contenuto.hidden) void rileggiPasskey();
    }, { documento });
    // Anche lasciare la pagina chiude l'apertura; tornando indietro dalla cache del browser si conferma di nuovo.
    (documento.defaultView ?? globalThis).addEventListener?.('pagehide', () => esci({ uscitaDallaPagina: true }));

    // Campo e pulsanti nascono disattivati: senza questo script il modulo non può partire.
    if (occhio) collegaOcchio(occhio);
    campo.disabled = false;
    conferma.disabled = false;
    if (usaPasskey) usaPasskey.disabled = false;
    aggiornaPasskey({ passkey: pannello.dataset.passkey === 'true' });
    return true;
}
