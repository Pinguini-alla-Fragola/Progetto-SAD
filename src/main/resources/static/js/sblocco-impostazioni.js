/**
 * Sblocco delle impostazioni del Banco con la password delle impostazioni.
 *
 * Le impostazioni bloccate restano nascoste dietro il pannello di sblocco; dopo lo sblocco i moduli delle impostazioni
 * ricevono {@link EVENTI.IMPOSTAZIONI_SBLOCCATE} e leggono i dati. Il server le richiude dopo un periodo senza attività:
 * il primo 403 con il codice delle impostazioni bloccate, o il ritorno alla sezione, riporta il pannello. Scrivere o
 * cliccare nelle impostazioni conta come attività anche senza salvare. Il pannello nasconde le impostazioni senza
 * toglierle, così quello che non era salvato resta lì dopo il nuovo sblocco.
 * Senza protezione configurata il pannello non c'è e questo modulo non fa nulla.
 */
import { api, ErroreHttp } from './area-client.js';
import { EVENTI, ascolta, pubblica } from './eventi-area.js';
import { messaggioErrore, mostraEsito } from './esiti-form.js';

const URL_SBLOCCO = '/api/impostazioni/sblocco';
/** Al più un segnale di attività al minuto: basta a tenere aperto uno sblocco di qualche minuto. */
const INTERVALLO_ATTIVITA_MS = 60_000;
const MESSAGGI = Object.freeze({
    vuota: 'Scrivi la password delle impostazioni.',
    verifica: 'Verifica in corso…',
    richiuse: minuti => `Le impostazioni si sono richiuse dopo ${minuti} minuti senza attività. `
        + 'Quello che non hai salvato è ancora qui: sbloccale per continuare.',
    bloccate: 'Hai richiuso le impostazioni.',
    sbloccate: 'Impostazioni sbloccate.'
});

// Sessione terminata e troppi tentativi hanno già un testo chiaro per stato; per il resto vale quello del server.
const STATI_CON_TESTO_PROPRIO = new Set([401, 429]);

/** Messaggio di un errore dello sblocco: quello del server sulla password, altrimenti quello generale. */
export function messaggioSblocco(causa) {
    if (!(causa instanceof ErroreHttp)) return messaggioErrore(causa);
    if (STATI_CON_TESTO_PROPRIO.has(causa.stato)) return causa.message;
    return causa.campi?.password || causa.messaggioServer || causa.message;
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
    const blocca = attivo?.querySelector('[data-sblocco-blocca]');
    const annuncio = attivo?.querySelector('[data-sblocco-annuncio]');
    const aiutoCampo = campo.getAttribute('aria-describedby');
    const minuti = pannello.dataset.minuti || '15';
    let occupato = false;
    let ultimaAttivita = 0;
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

    const mostraSbloccate = stato => {
        form.reset();
        segnaCampo(false);
        mostraEsito(esito, '');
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

    const mostraBloccate = (messaggio = '') => {
        const eranoAperte = !contenuto.hidden;
        contenuto.hidden = true;
        if (attivo) attivo.hidden = true;
        if (annuncio) annuncio.textContent = '';
        pannello.hidden = false;
        mostraEsito(esito, messaggio);
        if (eranoAperte && sezione && !sezione.hidden) titolo.focus();
    };

    /** Rilegge lo stato senza rinnovare lo sblocco; restituisce null se il server non risponde. */
    const leggiStato = async () => {
        try {
            return await api(URL_SBLOCCO);
        } catch {
            return null;
        }
    };

    async function sblocca(password) {
        if (occupato) return;
        occupato = true;
        conferma.disabled = true;
        pannello.setAttribute('aria-busy', 'true');
        mostraEsito(esito, MESSAGGI.verifica);
        try {
            const stato = await api(`${URL_SBLOCCO}/password`, { method: 'POST', body: { password } });
            mostraSbloccate(stato);
            riprendi();
        } catch (causa) {
            mostraEsito(esito, messaggioSblocco(causa), { errore: true, mostraLogin: causa?.stato === 401 });
            if (causa?.campi?.password) {
                segnaCampo(true);
                campo.select();
                campo.focus();
            } else {
                esito.focus();
            }
        } finally {
            occupato = false;
            conferma.disabled = false;
            pannello.removeAttribute('aria-busy');
        }
    }

    form.addEventListener('submit', event => {
        event.preventDefault();
        if (!campo.value.trim()) {
            segnaCampo(true);
            mostraEsito(esito, MESSAGGI.vuota, { errore: true });
            campo.focus();
            return;
        }
        void sblocca(campo.value);
    });
    campo.addEventListener('input', () => segnaCampo(false));

    blocca?.addEventListener('click', async () => {
        blocca.disabled = true;
        try {
            await api(URL_SBLOCCO, { method: 'DELETE' });
        } catch (causa) {
            // Anche senza risposta le impostazioni si nascondono: il server le richiude comunque per inattività.
            if (causa?.stato === 401) mostraEsito(esito, causa.message, { errore: true, mostraLogin: true });
        } finally {
            blocca.disabled = false;
        }
        daRiprendere = null;
        mostraBloccate(MESSAGGI.bloccate);
        await leggiStato();
    });

    ascolta(EVENTI.IMPOSTAZIONI_BLOCCATE, async dettaglio => {
        if (contenuto.hidden) return;
        messaggioRichiuse = dettaglio?.messaggio ?? '';
        const attuale = documento.activeElement;
        daRiprendere = attuale && contenuto.contains(attuale) ? attuale : ultimoFocus;
        mostraBloccate(MESSAGGI.richiuse(minuti));
        await leggiStato();
    }, { documento });

    // Il server conta come attività solo le richieste: chi scrive senza salvare segnala di esserci, al più una volta al minuto.
    const segnalaAttivita = () => {
        if (contenuto.hidden || Date.now() - ultimaAttivita < INTERVALLO_ATTIVITA_MS) return;
        ultimaAttivita = Date.now();
        // Un 403 riporta il pannello tramite IMPOSTAZIONI_BLOCCATE; gli altri errori non cambiano nulla.
        api(`${URL_SBLOCCO}/attivita`, { method: 'POST' }).catch(() => {});
    };
    for (const evento of ['input', 'keydown', 'pointerdown']) {
        contenuto.addEventListener(evento, segnalaAttivita, { passive: true });
    }
    contenuto.addEventListener('focusin', event => { ultimoFocus = event.target; });

    // Tornando alla sezione si controlla che lo sblocco valga ancora, senza rinnovarlo.
    ascolta(EVENTI.SEZIONE_MOSTRATA, async dettaglio => {
        if (dettaglio?.pannello !== sezione || contenuto.hidden) return;
        const stato = await leggiStato();
        if (stato && !stato.sbloccate) mostraBloccate(MESSAGGI.richiuse(minuti));
    }, { documento });

    if (!contenuto.hidden) {
        ultimaAttivita = Date.now();
        pubblica(EVENTI.IMPOSTAZIONI_SBLOCCATE, null, documento);
    }
    return true;
}
