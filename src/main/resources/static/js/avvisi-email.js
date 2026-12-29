/**
 * Avvisi email di una comunicazione inviata (#320). Nella pagina della comunicazione il Banco li vede solo quando
 * qualcosa non va: quante email non sono partite, con il comando per rimetterle in coda, e quali destinatari non
 * l'hanno ricevuta. Gli stati vengono dal server; l'avviso è un canale a parte e non vale come conferma di lettura,
 * che resta quella data dal destinatario nell'app.
 */
import { api } from './area-client.js';
import { el } from './dom.js';
import { mostraAttesa, mostraEsito } from './esiti-form.js';
import { LetturaRecente } from './lettura-recente.js';

/**
 * Gli avvisi in coda di solito partono in pochi secondi, ma un nuovo tentativo automatico arriva dopo almeno un
 * minuto: finché la pagina è aperta e resta qualcosa in coda si rileggono spesso all'inizio, poi ogni minuto.
 */
const ATTESA_AGGIORNAMENTO_MS = 4000;
const AGGIORNAMENTI_RAPIDI = 5;
const ATTESA_AGGIORNAMENTO_LENTO_MS = 60_000;
/** Dopo questi stati HTTP una rilettura non può più riuscire da sola: il timer si ferma. */
const ESITI_DEFINITIVI = [401, 403, 404];

function testoNonInviati(numero) {
    return numero === 1 ? '1 email di avviso non è partita.' : `${numero} email di avviso non sono partite.`;
}

function testoRipetizione(rimessi) {
    if (!rimessi) return 'Nessuna email da inviare di nuovo.';
    return rimessi === 1 ? '1 email rimessa in coda.' : `${rimessi} email rimesse in coda.`;
}

/**
 * Avvisi email di una comunicazione: la riga dei non inviati e lo stato per destinatario. {@code aperto} dice se la
 * pagina è ancora mostrata; {@code alCambio} viene chiamata quando gli avvisi cambiano dopo il primo caricamento
 * (ripetizione o aggiornamento), per ridisegnare l'elenco dei destinatari.
 */
export function avvisiEmail(id, { aperto }) {
    const percorso = `/api/comunicazioni/${encodeURIComponent(id)}/avvisi-email`;
    const sezione = el('div', null, 'avvisi-email');
    const riepilogo = el('p', null, 'avvisi-riepilogo');
    const ripeti = el('button', 'Invia di nuovo', 'btn btn-quiet btn-sm');
    ripeti.type = 'button';
    const esito = el('p', null, 'picus-esito');
    esito.setAttribute('role', 'status');
    esito.tabIndex = -1;
    sezione.append(riepilogo, ripeti, esito);

    let perDestinatario = new Map();
    let viaEmail = false;
    let aggiornamenti = 0;
    let timer;
    // Ogni lettura, un caricamento o una ripetizione riuscita superano le letture già partite, che si annullano.
    const letture = new LetturaRecente();
    const controllo = {
        sezione,
        alCambio: () => {},
        avvisoDi: destinatarioId => perDestinatario.get(destinatarioId),
        /** {@return se l'avviso è passato anche per email: non lo è se la posta non è configurata} */
        inviatiViaEmail: () => viaEmail
    };

    function mostraSezione() {
        sezione.hidden = riepilogo.hidden && !esito.textContent;
    }

    /** Una lettura non riuscita ({@code null}) non mostra nulla: gli avvisi sono un canale in più, non il principale. */
    function mostra(avvisi) {
        perDestinatario = new Map((avvisi ?? []).map(avviso => [avviso.destinatarioId, avviso]));
        viaEmail = Boolean(avvisi?.some(avviso => avviso.stato !== 'SIMULATO'));
        const nonInviati = avvisi?.filter(avviso => avviso.stato === 'NON_RIUSCITO').length ?? 0;
        riepilogo.textContent = nonInviati ? testoNonInviati(nonInviati) : '';
        riepilogo.hidden = !nonInviati;
        ripeti.hidden = !nonInviati;
        mostraSezione();
        pianifica(avvisi?.some(avviso => avviso.stato === 'IN_CODA'));
    }

    function pianifica(inCoda) {
        clearTimeout(timer);
        if (inCoda) timer = setTimeout(aggiorna, aggiornamenti < AGGIORNAMENTI_RAPIDI ? ATTESA_AGGIORNAMENTO_MS : ATTESA_AGGIORNAMENTO_LENTO_MS);
    }

    async function leggi(signal, automatica = false) {
        try {
            const avvisi = await api(percorso, { condividi: false, signal, automatica });
            return { avvisi: Array.isArray(avvisi) ? avvisi : null };
        } catch (causa) {
            return { avvisi: null, definitivo: ESITI_DEFINITIVI.includes(causa?.stato) };
        }
    }

    async function aggiorna() {
        if (!aperto()) return;
        aggiornamenti++;
        const lettura = letture.avvia();
        // La rilettura del timer non è un'azione dell'utente: non allunga la sessione (ADR-011).
        const { avvisi, definitivo } = await leggi(lettura.signal, true);
        // Pagina lasciata durante la lettura: non si aggiorna e non si rilegge più.
        if (!aperto()) return;
        // Superata da un esito più recente, che ha già pianificato le letture successive.
        if (!lettura.attuale()) return;
        // Una lettura non riuscita non cancella gli ultimi esiti: restano in coda e, se l'errore può passare, si
        // riprova al giro successivo.
        if (!avvisi) {
            if (!definitivo) pianifica(true);
            return;
        }
        mostra(avvisi);
        controllo.alCambio();
    }

    /** Caricamento all'apertura e dopo un promemoria, che rimette in coda gli avvisi di chi non ha letto. */
    controllo.carica = async () => {
        const lettura = letture.avvia();
        clearTimeout(timer);
        aggiornamenti = 0;
        mostraEsito(esito, '');
        const { avvisi } = await leggi(lettura.signal);
        if (lettura.attuale()) mostra(avvisi);
    };

    ripeti.addEventListener('click', async () => {
        ripeti.disabled = true;
        mostraAttesa(esito, 'Nuovo invio');
        mostraSezione();
        try {
            const risposta = await api(`${percorso}/ripetizione`, { method: 'POST' });
            mostraEsito(esito, testoRipetizione(risposta?.rimessiInCoda));
            if (Array.isArray(risposta?.avvisi)) {
                letture.annulla();
                aggiornamenti = 0;
                mostra(risposta.avvisi);
                controllo.alCambio();
            }
            // Senza più email da inviare il pulsante sparisce: il focus passa all'esito invece di perdersi.
            if (ripeti.hidden) esito.focus();
        } catch (errore) {
            mostraEsito(esito, errore.messaggioServer || errore.message, { errore: true });
        } finally {
            ripeti.disabled = false;
        }
    });

    riepilogo.hidden = true;
    ripeti.hidden = true;
    sezione.hidden = true;
    return controllo;
}
