/**
 * Avvisi email di una comunicazione inviata (#320): il Banco vede, per ogni destinatario, se l'email di avviso è
 * partita e può rimettere in coda quelle non riuscite. Gli stati vengono dal server; l'avviso è un canale a parte e
 * non vale come conferma di ricezione, che resta quella data dal destinatario nell'app.
 */
import { api } from './area-client.js';
import { el } from './dom.js';

const STATI = {
    IN_CODA: () => ({ testo: 'In invio', tono: 'attesa' }),
    INVIATO: () => ({ testo: 'Inviato', tono: 'ok' }),
    SIMULATO: () => ({ testo: 'Non inviato (posta non configurata)', tono: 'neutro' }),
    NON_RIUSCITO: () => ({ testo: 'Non inviato', tono: 'errore' }),
    DESTINATARIO_NON_ATTIVO: () => ({ testo: 'Non inviato (account non più attivo)', tono: 'neutro' })
};

/** Conteggi del riepilogo, nell'ordine in cui si leggono: prima ciò che richiede un'azione. */
const CONTEGGI = [
    ['NON_RIUSCITO', 'errore', 'non inviato', 'non inviati'],
    ['IN_CODA', 'attesa', 'in invio', 'in invio'],
    ['INVIATO', 'ok', 'inviato', 'inviati'],
    ['SIMULATO', 'neutro', 'non inviato (posta non configurata)', 'non inviati (posta non configurata)'],
    ['DESTINATARIO_NON_ATTIVO', 'neutro', 'account non attivo', 'account non attivi']
];

/**
 * Gli avvisi in coda di solito partono in pochi secondi, ma un nuovo tentativo automatico arriva dopo almeno un
 * minuto: finché la comunicazione è aperta e resta qualcosa in coda si rileggono spesso all'inizio, poi ogni minuto.
 */
const ATTESA_AGGIORNAMENTO_MS = 4000;
const AGGIORNAMENTI_RAPIDI = 5;
const ATTESA_AGGIORNAMENTO_LENTO_MS = 60_000;

/** Testo e tono di un avviso; uno stato sconosciuto si mostra com'è. */
export function descriviAvviso(avviso) {
    return STATI[avviso.stato]?.(avviso) ?? { testo: avviso.stato, tono: 'neutro' };
}

function testoRipetizione(rimessi) {
    if (!rimessi) return 'Nessun avviso da ripetere.';
    return rimessi === 1 ? '1 avviso rimesso in coda.' : `${rimessi} avvisi rimessi in coda.`;
}

function conteggi(avvisi) {
    const perStato = new Map();
    for (const { stato } of avvisi) perStato.set(stato, (perStato.get(stato) ?? 0) + 1);
    return CONTEGGI.filter(([stato]) => perStato.has(stato)).map(([stato, tono, uno, molti]) => {
        const numero = perStato.get(stato);
        const voce = el('span', `${numero} ${numero === 1 ? uno : molti}`, 'avvisi-conteggio');
        voce.dataset.tono = tono;
        return voce;
    });
}

/** Stato dell'avviso sotto il nome del destinatario, nell'elenco delle ricezioni. */
export function statoAvvisoDestinatario(avviso) {
    const { testo, tono } = descriviAvviso(avviso);
    const voce = el('span', `Email: ${testo}`, 'picus-meta receipt-email');
    voce.dataset.tono = tono;
    return voce;
}

/**
 * Avvisi email di una comunicazione: la sezione per la colonna laterale e gli stati per destinatario. {@code aperto}
 * dice se la comunicazione è ancora aperta e mostrata nella pagina; {@code alCambio} viene chiamata quando gli avvisi
 * cambiano dopo il primo caricamento (ripetizione o aggiornamento), per ridisegnare l'elenco dei destinatari.
 */
export function avvisiEmail(id, { aperto }) {
    const percorso = `/api/comunicazioni/${encodeURIComponent(id)}/avvisi-email`;
    const sezione = el('section', null, 'message-email');
    sezione.setAttribute('aria-label', 'Avvisi email');
    const riepilogo = el('p', null, 'avvisi-riepilogo');
    const nota = el('p', 'L’avviso email non vale come conferma di ricezione.', 'picus-meta');
    const ripeti = el('button', 'Riprova gli avvisi non inviati', 'btn btn-secondary btn-sm');
    ripeti.type = 'button';
    const esito = el('p', null, 'picus-esito');
    esito.setAttribute('role', 'status');
    esito.tabIndex = -1;
    sezione.append(el('h4', 'Avvisi email'), riepilogo, nota, ripeti, esito);

    let perDestinatario = new Map();
    let aggiornamenti = 0;
    let timer;
    // Un caricamento o una ripetizione riuscita superano le letture già partite, che arrivate tardi si scartano.
    let versione = 0;
    const controllo = { sezione, alCambio: () => {}, avvisoDi: destinatarioId => perDestinatario.get(destinatarioId) };

    function mostra(avvisi) {
        perDestinatario = new Map((avvisi ?? []).map(avviso => [avviso.destinatarioId, avviso]));
        nota.hidden = !avvisi?.length;
        ripeti.hidden = !avvisi?.some(avviso => avviso.stato === 'NON_RIUSCITO');
        if (avvisi?.length) riepilogo.replaceChildren(...conteggi(avvisi));
        else riepilogo.textContent = avvisi ? 'Nessun avviso email per questa comunicazione.' : 'Stato degli avvisi non disponibile.';
        pianifica(avvisi?.some(avviso => avviso.stato === 'IN_CODA'));
    }

    function pianifica(inCoda) {
        clearTimeout(timer);
        if (inCoda) timer = setTimeout(aggiorna, aggiornamenti < AGGIORNAMENTI_RAPIDI ? ATTESA_AGGIORNAMENTO_MS : ATTESA_AGGIORNAMENTO_LENTO_MS);
    }

    async function leggi() {
        try {
            const avvisi = await api(percorso);
            return Array.isArray(avvisi) ? avvisi : null;
        } catch {
            return null;
        }
    }

    async function aggiorna() {
        if (!aperto()) return;
        aggiornamenti++;
        const lettura = versione;
        const avvisi = await leggi();
        // Chiusa o tolta dall'elenco durante la lettura, la comunicazione non si aggiorna e non si rilegge più.
        if (!aperto()) return;
        // Superata da un esito più recente, che ha già pianificato le letture successive.
        if (lettura !== versione) return;
        // Una lettura non riuscita non cancella gli ultimi esiti: restano in coda e si riprova al giro successivo.
        if (!avvisi) {
            pianifica(true);
            return;
        }
        mostra(avvisi);
        controllo.alCambio();
    }

    /** Primo caricamento a ogni apertura: senza avvisi le ricezioni restano comunque visibili. */
    controllo.carica = async () => {
        const lettura = ++versione;
        clearTimeout(timer);
        aggiornamenti = 0;
        riepilogo.textContent = 'Caricamento degli avvisi…';
        esito.textContent = '';
        const avvisi = await leggi();
        if (lettura === versione) mostra(avvisi);
    };

    ripeti.addEventListener('click', async () => {
        ripeti.disabled = true;
        esito.classList.remove('picus-errore');
        esito.textContent = 'Nuovo invio in corso…';
        try {
            const risposta = await api(`${percorso}/ripetizione`, { method: 'POST' });
            esito.textContent = testoRipetizione(risposta?.rimessiInCoda);
            if (Array.isArray(risposta?.avvisi)) {
                versione++;
                aggiornamenti = 0;
                mostra(risposta.avvisi);
                controllo.alCambio();
            }
            // Senza più avvisi da ripetere il pulsante sparisce: il focus passa all'esito invece di perdersi.
            if (ripeti.hidden) esito.focus();
        } catch (errore) {
            esito.textContent = errore.messaggioServer || errore.message;
            esito.classList.add('picus-errore');
        } finally {
            ripeti.disabled = false;
        }
    });

    nota.hidden = true;
    ripeti.hidden = true;
    return controllo;
}
