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
import { avviaAttesa } from './attesa-pulsante.js';
import { api, ErroreHttp, INTESTAZIONE_SBLOCCO, numeroUltimaRichiesta, usaChiaveSblocco } from './area-client.js';
import { collegaOcchio } from './campo-password.js';
import { EVENTI, ascolta, pubblica } from './eventi-area.js';
import { messaggioErrore, mostraEsito } from './esiti-form.js';
import { passkeySupportate } from './passkey.js';
import { messaggioSbloccoPasskey, offrePasskey, sbloccaConPasskey } from './sblocco-passkey.js';

const URL_SBLOCCO = '/api/impostazioni/sblocco';
const MESSAGGI = Object.freeze({
    vuota: 'Scrivi la password delle impostazioni.',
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

/** Il pannello di sblocco di una pagina e le impostazioni che nasconde. */
class SbloccoImpostazioni {
    // Chiave dell'apertura in corso; null con le impostazioni bloccate.
    #chiave = null;
    #occupato = false;
    // Toglie i tre puntini dal pulsante che ha avviato la conferma in corso.
    #fineAttesa = null;
    // Numero dell'apertura in corso: cresce a ogni uscita, così un tentativo partito prima non vale per la successiva.
    #apertura = 0;
    // Ultima richiesta partita prima dello sblocco attuale: un suo 403 riguarda un'apertura che non c'è più.
    #ultimaPrimaDelloSblocco = 0;
    // Messaggio del 403 che ha richiuso le impostazioni e controllo su cui si stava lavorando, da riprendere.
    #messaggioRichiuse = '';
    #daRiprendere = null;
    // Un pulsante disattivato durante il salvataggio perde il fuoco: si ricorda l'ultimo controllo che lo aveva.
    #ultimoFocus = null;

    constructor(documento, pannello, contenuto) {
        this.documento = documento;
        this.pannello = pannello;
        this.contenuto = contenuto;
        const parte = nome => pannello.querySelector(`[data-sblocco-${nome}]`);
        this.sezione = pannello.closest('.area-panel');
        this.titolo = pannello.querySelector('h2');
        this.form = parte('form');
        this.campo = this.form.elements.password;
        this.conferma = this.form.querySelector('button[type="submit"]');
        this.esito = parte('esito');
        this.usaPasskey = parte('usa-passkey');
        this.occhio = this.form.querySelector('[data-occhio]');
    }

    /** Un campo errato è descritto anche dall'esito, così chi usa un lettore di schermo sente l'errore sul campo. */
    segnaCampo(errato) {
        if (errato) {
            this.campo.setAttribute('aria-invalid', 'true');
            this.campo.setAttribute('aria-describedby', this.esito.id);
        } else {
            this.campo.removeAttribute('aria-invalid');
            this.campo.removeAttribute('aria-describedby');
        }
    }

    /** Il pannello offre la passkey solo se l'account ne ha una e il browser la sa usare. */
    aggiornaPasskey(stato) {
        if (this.usaPasskey) this.usaPasskey.hidden = !offrePasskey(stato);
    }

    /** Al ritorno del pannello si rilegge: chi ha appena aggiunto o tolto una passkey trova subito i modi giusti. */
    async rileggiPasskey() {
        if (!this.usaPasskey || !passkeySupportate()) return;
        try {
            this.aggiornaPasskey(await api(URL_SBLOCCO, { condividi: false }));
        } catch {
            // Senza risposta il pannello resta com'era: la password funziona comunque.
        }
    }

    /** Smette di mandare la chiave e la restituisce, per annullarla sul server. */
    #dimenticaChiave() {
        const dimenticata = this.#chiave;
        this.#chiave = null;
        usaChiaveSblocco(null);
        return dimenticata;
    }

    /** Il pannello prende il posto delle impostazioni, che restano nella pagina con quello che non era salvato. */
    #mostraPannello() {
        this.contenuto.hidden = true;
        this.pannello.hidden = false;
    }

    #pulisciModulo() {
        this.form.reset();
        this.segnaCampo(false);
        mostraEsito(this.esito, '');
    }

    #mostraSbloccate(nuova) {
        this.#chiave = nuova;
        usaChiaveSblocco(nuova);
        this.#ultimaPrimaDelloSblocco = numeroUltimaRichiesta();
        this.#pulisciModulo();
        this.pannello.hidden = true;
        this.contenuto.hidden = false;
        // Gli esiti rimasti con il messaggio del blocco smentirebbero lo sblocco appena fatto.
        if (this.#messaggioRichiuse) {
            for (const nodo of this.contenuto.querySelectorAll('.picus-esito')) {
                if (nodo.textContent.includes(this.#messaggioRichiuse)) mostraEsito(nodo, '');
            }
            this.#messaggioRichiuse = '';
        }
        pubblica(EVENTI.IMPOSTAZIONI_SBLOCCATE, null, this.documento);
    }

    /** Il controllo su cui si stava lavorando, se c'è ancora, altrimenti la scheda selezionata. */
    #riprendi() {
        const controllo = this.#daRiprendere;
        this.#daRiprendere = null;
        const visibile = controllo?.isConnected && this.contenuto.contains(controllo) && !controllo.closest('[hidden]')
            && !controllo.disabled;
        (visibile ? controllo : this.contenuto.querySelector('[role="tab"][aria-selected="true"]'))?.focus();
    }

    /** Durante una conferma, con la password o con la passkey, nessuna delle due può ripartire. */
    /**
     * Durante una conferma il pulsante premuto mostra i tre puntini, come quello dell'accesso, e nessuno dei due
     * riparte; restano attivi e con il loro colore, così il fuoco non si perde e non lampeggiano in grigio.
     */
    #segnaOccupato(attivo, pulsante = null) {
        this.#occupato = attivo;
        this.#fineAttesa?.();
        this.#fineAttesa = null;
        for (const altro of [this.conferma, this.usaPasskey]) {
            if (!altro) continue;
            if (attivo) altro.setAttribute('aria-disabled', 'true');
            else altro.removeAttribute('aria-disabled');
        }
        if (attivo && pulsante) this.#fineAttesa = avviaAttesa(pulsante);
        if (attivo) this.pannello.setAttribute('aria-busy', 'true');
        else this.pannello.removeAttribute('aria-busy');
    }

    /**
     * Uscita dalla sezione o dalla pagina: la prossima apertura chiede di nuovo la conferma. Un tentativo ancora in
     * corso appartiene all'apertura che si chiude: non tiene occupato il pannello e il suo esito non varrà più.
     */
    esci({ uscitaDallaPagina = false } = {}) {
        this.#apertura += 1;
        this.#daRiprendere = null;
        const dimenticata = this.#dimenticaChiave();
        if (dimenticata) annullaSulServer(dimenticata, uscitaDallaPagina);
        this.#segnaOccupato(false);
        this.#mostraPannello();
        this.#pulisciModulo();
    }

    /** Il server non accetta più la chiave: si conferma di nuovo, ripartendo da dove si lavorava. */
    richiudi(messaggio) {
        if (this.contenuto.hidden) return;
        const attuale = this.documento.activeElement;
        this.#daRiprendere = attuale && this.contenuto.contains(attuale) ? attuale : this.#ultimoFocus;
        this.#messaggioRichiuse = messaggio ?? '';
        this.#dimenticaChiave();
        this.#mostraPannello();
        // Un avviso, non una conferma: testo semplice, senza il riquadro verde.
        mostraEsito(this.esito, MESSAGGI.richiuse, { neutro: true });
        if (this.sezione && !this.sezione.hidden) this.titolo.focus();
        void this.rileggiPasskey();
    }

    /** L'errore della password va sul campo; gli altri restano nell'esito, che prende il fuoco. */
    #mostraErroreSblocco(causa, messaggio) {
        mostraEsito(this.esito, messaggio, { errore: true, mostraLogin: sessioneTerminata(causa) });
        // 409: l'account non ha più passkey, o la protezione è spenta. Resta solo la password.
        if (causa?.stato === 409) this.aggiornaPasskey(null);
        if (causa?.campi?.password) {
            this.segnaCampo(true);
            this.campo.select();
            this.campo.focus();
        } else {
            this.esito.focus();
        }
    }

    /**
     * Conferma l'identità e, se il server sblocca, mostra le impostazioni. Il tentativo vale solo per l'apertura in cui
     * è partito: se intanto si è usciti dalla sezione o dalla pagina, anche tornando subito, la chiave ricevuta si
     * annulla e il pannello resta com'è, così le impostazioni non si aprono senza una conferma data in questa apertura.
     *
     * @param {() => Promise<{chiave: string}>} richiesta conferma da inviare, risolta con la chiave dell'apertura
     * @param {HTMLElement} pulsante il pulsante premuto, che mostra i tre puntini mentre si attende
     * @param {(causa: unknown) => string} messaggio testo di una conferma non riuscita
     */
    async sblocca(richiesta, pulsante, messaggio) {
        if (this.#occupato) return;
        const mia = this.#apertura;
        const superato = () => mia !== this.#apertura;
        this.#segnaOccupato(true, pulsante);
        mostraEsito(this.esito, '');
        try {
            const { chiave: nuova } = await richiesta();
            if (superato() || this.sezione?.hidden) {
                annullaSulServer(nuova);
                if (!superato()) this.#pulisciModulo();
                return;
            }
            this.#mostraSbloccate(nuova);
            this.#riprendi();
        } catch (causa) {
            if (!superato()) this.#mostraErroreSblocco(causa, messaggio(causa));
        } finally {
            if (!superato()) this.#segnaOccupato(false);
        }
    }

    #confermaPassword(event) {
        event.preventDefault();
        // Durante un'attesa i pulsanti restano attivi (aria-disabled): un secondo tocco non valida né sposta il fuoco.
        if (this.#occupato) return;
        const password = this.campo.value;
        if (!password.trim()) {
            this.segnaCampo(true);
            mostraEsito(this.esito, MESSAGGI.vuota, { errore: true });
            this.campo.focus();
            return;
        }
        const conPassword = () => api(`${URL_SBLOCCO}/password`, { method: 'POST', body: { password } });
        void this.sblocca(conPassword, this.conferma, messaggioSblocco);
    }

    collega() {
        this.form.addEventListener('submit', event => this.#confermaPassword(event));
        this.campo.addEventListener('input', () => this.segnaCampo(false));
        this.usaPasskey?.addEventListener('click', () => {
            if (this.#occupato) return;
            this.segnaCampo(false);
            void this.sblocca(sbloccaConPasskey, this.usaPasskey, messaggioSbloccoPasskey);
        });
        this.#ascoltaArea();
        // Campo e pulsanti nascono disattivati: senza questo script il modulo non può partire.
        if (this.occhio) collegaOcchio(this.occhio);
        this.campo.disabled = false;
        this.conferma.disabled = false;
        if (this.usaPasskey) this.usaPasskey.disabled = false;
        this.aggiornaPasskey({ passkey: this.pannello.dataset.passkey === 'true' });
    }

    #ascoltaArea() {
        const documento = this.documento;
        ascolta(EVENTI.IMPOSTAZIONI_BLOCCATE, dettaglio => {
            if (this.contenuto.hidden || Number(dettaglio?.richiesta) <= this.#ultimaPrimaDelloSblocco) return;
            this.richiudi(dettaglio?.messaggio);
        }, { documento });
        this.contenuto.addEventListener('focusin', event => { this.#ultimoFocus = event.target; });
        // Uscire dalla sezione richiude le impostazioni; tornarci rilegge se l'account ha una passkey.
        ascolta(EVENTI.SEZIONE_MOSTRATA, dettaglio => {
            if (dettaglio?.pannello !== this.sezione) this.esci();
            else if (this.contenuto.hidden) void this.rileggiPasskey();
        }, { documento });
        // Anche lasciare la pagina chiude l'apertura; tornando indietro dalla cache del browser si conferma di nuovo.
        (documento.defaultView ?? globalThis).addEventListener?.('pagehide', () => this.esci({ uscitaDallaPagina: true }));
    }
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
    new SbloccoImpostazioni(documento, pannello, contenuto).collega();
    return true;
}
