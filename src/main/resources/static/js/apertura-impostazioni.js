import { api } from './area-client.js';
import { EVENTI, ascolta } from './eventi-area.js';
import { mostraEsito } from './esiti-form.js';

/**
 * Lettura di una scheda delle impostazioni del Banco: parte la prima volta che la scheda si vede e si ripete a ogni
 * nuova apertura delle impostazioni, cioè dopo ogni sblocco o, senza protezione, a ogni ritorno nella sezione. Così
 * chi rientra vede le regole in vigore, anche se nel frattempo le ha cambiate un altro account del Banco.
 *
 * Una nuova apertura chiede sempre una nuova lettura, anche se quella di un'apertura precedente è ancora in corso:
 * per questo `leggi` deve partire comunque e scartare i risultati delle letture e dei salvataggi superati.
 *
 * @param {HTMLElement} scheda pannello della scheda, dentro la sezione Impostazioni
 * @param {() => unknown} leggi lettura dei dati della scheda, che parte anche con un'altra in corso
 * @param {Document} [documento] pagina con la scheda
 */
export function leggiAOgniApertura(scheda, leggi, documento = globalThis.document) {
    const sezione = scheda.closest('.area-panel');
    const contenuto = scheda.closest('[data-impostazioni-contenuto]');
    let letta = false;

    const leggiSeVisibile = () => {
        if (letta || sezione?.hidden || contenuto?.hidden || scheda.hidden) return undefined;
        letta = true;
        return leggi();
    };
    const nuovaApertura = () => {
        letta = false;
        return leggiSeVisibile();
    };

    ascolta(EVENTI.SEZIONE_MOSTRATA, dettaglio => {
        if (dettaglio?.pannello === sezione) nuovaApertura();
    }, { documento });
    ascolta(EVENTI.SCHEDA_MOSTRATA, leggiSeVisibile, { documento });
    ascolta(EVENTI.IMPOSTAZIONI_SBLOCCATE, nuovaApertura, { documento });
    return leggiSeVisibile();
}

/**
 * Segue le impostazioni cambiate da un altro account del Banco (#441): con la scheda in vista le rilegge; nascosta non
 * legge nulla, perché si rilegge alla prossima apertura. La rilettura non tocca esiti e campi che si stanno scrivendo.
 *
 * @param {HTMLElement} scheda pannello della scheda, dentro la sezione Impostazioni
 * @param {(occasione: {automatica?: boolean}) => unknown} rileggi rilettura in silenzio dei dati della scheda
 * @param {Function} segui iscrizione agli aggiornamenti automatici
 */
export function seguiImpostazioni(scheda, rileggi, segui) {
    const sezione = scheda.closest('.area-panel');
    const contenuto = scheda.closest('[data-impostazioni-contenuto]');
    segui('impostazioni', occasione =>
        (sezione?.hidden || contenuto?.hidden || scheda.hidden ? undefined : rileggi(occasione)));
}

/**
 * Collega la levetta di una scheda delle impostazioni del Banco a un'impostazione con revisione, come la privacy dei
 * dati e la conferma di lettura. Legge l'impostazione a ogni apertura e la segue quando la cambia un altro account; al
 * clic salva il valore opposto con la revisione letta, e un 409 rilegge la scelta in vigore e lo dice.
 *
 * Ogni lettura apre un turno e valgono solo i risultati del turno in corso: una lettura o un salvataggio partiti in
 * un'apertura precedente non mostrano uno stato superato e non toccano la levetta di quella nuova.
 *
 * @param {object} scheda
 * @param {HTMLElement} scheda.pannello pannello della scheda, dentro la sezione Impostazioni
 * @param {string} scheda.endpoint indirizzo che legge (GET) e salva (PUT) l'impostazione
 * @param {{leva: HTMLElement, riprova: HTMLElement, esito: HTMLElement}} scheda.nodi levetta, «Riprova» ed esito
 * @param {(impostazione: object) => boolean} scheda.accesa se la levetta è accesa per l'impostazione letta
 * @param {(accendere: boolean, versioneRecord: number) => object} scheda.corpo corpo del salvataggio
 * @param {(impostazione: object) => void} scheda.mostra disegna il resto della scheda per l'impostazione letta
 * @param {() => void} scheda.nascondi toglie il resto della scheda quando l'impostazione non si è potuta leggere
 * @param {() => Promise<boolean>} [scheda.confermaSpegnimento] chiede conferma prima di spegnere la levetta
 * @param {Function} scheda.segui iscrizione agli aggiornamenti automatici
 */
export function collegaLevaImpostazione({
    pannello, endpoint, nodi: { leva, riprova, esito }, accesa, corpo, mostra, nascondi, confermaSpegnimento, segui
}) {
    // L'impostazione letta, con la revisione che il server confronta al salvataggio.
    let impostazione = null;
    let inCorso = false;
    let turno = 0;
    const turnoAttuale = () => {
        const mio = turno;
        return () => mio === turno;
    };
    const leggiDalServer = opzioni => api(endpoint, { condividi: false, sblocco: true, ...opzioni });

    const disegna = letta => {
        impostazione = letta;
        mostra(letta);
        leva.setAttribute('aria-checked', String(accesa(letta)));
        leva.hidden = false;
        riprova.hidden = true;
    };
    const nonLetta = messaggio => {
        impostazione = null;
        nascondi();
        mostraEsito(esito, messaggio, { errore: true });
        leva.hidden = true;
        riprova.hidden = false;
    };
    const occupa = attivo => {
        inCorso = attivo;
        leva.disabled = attivo || !impostazione;
        if (attivo) leva.setAttribute('aria-busy', 'true');
        else leva.removeAttribute('aria-busy');
    };

    /** Legge l'impostazione in vigore, anche con un'altra lettura in corso: quella vecchia non conta più. */
    const leggi = async () => {
        turno += 1;
        const attuale = turnoAttuale();
        occupa(true);
        mostraEsito(esito, '');
        riprova.hidden = true;
        try {
            const letta = await leggiDalServer();
            if (attuale()) disegna(letta);
        } catch (errore) {
            if (attuale()) nonLetta(errore.message);
        } finally {
            if (attuale()) occupa(false);
        }
    };

    /** Dopo un 409 mostra l'impostazione in vigore e lo dice, se nel frattempo non è cominciata un'altra lettura. */
    const rileggiDopoConflitto = async attuale => {
        try {
            const letta = await leggiDalServer();
            if (!attuale()) return;
            disegna(letta);
            mostraEsito(esito, 'Un altro account ha appena cambiato l’impostazione: ora vedi quella aggiornata. '
                + 'Se serve, ripeti la scelta.', { errore: true });
        } catch (lettura) {
            if (attuale()) nonLetta('L’impostazione è cambiata e non si è potuta rileggere. ' + lettura.message);
        }
    };

    const salva = async (accendere, attuale) => {
        occupa(true);
        mostraEsito(esito, '');
        try {
            const salvata = await api(endpoint, {
                method: 'PUT',
                sblocco: true,
                // La revisione letta: se un altro account del Banco l'ha cambiata nel frattempo, il server risponde 409.
                body: corpo(accendere, impostazione.versioneRecord)
            });
            if (attuale()) disegna(salvata);
        } catch (errore) {
            if (!attuale()) return;
            if (errore.stato === 409) await rileggiDopoConflitto(attuale);
            else mostraEsito(esito, errore.message, { errore: true });
        } finally {
            if (attuale()) occupa(false);
        }
    };

    leva.addEventListener('click', async () => {
        if (inCorso || !impostazione) return;
        const attuale = turnoAttuale();
        const accendere = !accesa(impostazione);
        if (!accendere && confermaSpegnimento && !await confermaSpegnimento()) return;
        // Mentre si confermava può essere cominciata un'altra apertura: la scelta valeva per quella di prima.
        if (attuale()) await salva(accendere, attuale);
    });
    riprova.addEventListener('click', () => void leggi());

    // Un altro account del Banco ha cambiato l'impostazione: si rilegge senza interrompere una scelta in corso.
    const rileggi = async ({ automatica } = {}) => {
        if (inCorso || !impostazione) return;
        const attuale = turnoAttuale();
        try {
            const letta = await leggiDalServer({ automatica });
            if (attuale() && !inCorso) disegna(letta);
        } catch {
            // Resta lo stato di prima: la prossima apertura lo rilegge.
        }
    };
    seguiImpostazioni(pannello, rileggi, segui);
    return leggiAOgniApertura(pannello, leggi);
}
