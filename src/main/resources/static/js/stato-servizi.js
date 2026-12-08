/**
 * Collegamento «Stato dei servizi» della pagina di accesso: legge lo stato complessivo dai dati pubblici del servizio
 * di stato ({@code stato.json} accanto alla pagina collegata) e lo mostra con un pallino colorato. Se i dati non
 * arrivano o sono scaduti il collegamento resta neutro e porta comunque alla pagina di stato.
 */

export const ATTESA_MASSIMA_MS = 5000;
/** Tra due letture passa almeno questo tempo, anche se un rapporto scade prima. */
export const RILETTURA_MINIMA_MS = 30_000;
/** Ritardo massimo accettato da setTimeout: oltre, il browser lo eseguirebbe subito. */
const RITARDO_MASSIMO_MS = 2_147_483_647;
const PREFISSO = 'Stato dei servizi: ';

/** Stato complessivo ({@code riepilogo}) → testo breve e tono del pallino. */
const STATI = {
    OPERATIVO: ['Servizi attivi', 'ok'],
    DEGRADATO: ['Servizi rallentati', 'attenzione'],
    MANUTENZIONE: ['Manutenzione in corso', 'attenzione'],
    GUASTO_PARZIALE: ['Disservizio parziale', 'guasto'],
    INTERRUZIONE: ['Servizi non disponibili', 'guasto']
};

/**
 * Testo e tono da mostrare per i dati pubblici, o {@code null} se lo stato non è noto: rilevazione scaduta (lo dice
 * il servizio o la validità che il servizio stesso indica) oppure riepilogo sconosciuto.
 *
 * @param {object} dati contenuto di {@code stato.json}
 * @param {number} [adesso] istante della lettura, in millisecondi
 * @returns {{testo: string, tono: string} | null}
 */
export function statoDaMostrare(dati, adesso = Date.now()) {
    const validoFinoA = Date.parse(dati?.validoFinoA);
    if (Number.isFinite(validoFinoA) && adesso > validoFinoA) return null;
    const stato = Object.hasOwn(STATI, dati?.riepilogo) ? STATI[dati.riepilogo] : null;
    return stato && { testo: stato[0], tono: stato[1] };
}

/**
 * Aggiorna il collegamento con lo stato letto. La lettura non porta cookie, ha un tempo massimo e non blocca la
 * pagina. Senza un rapporto valido (errore, dati scaduti o sconosciuti) il collegamento torna neutro. Uno stato
 * mostrato vale fino al {@code validoFinoA} del rapporto: allora il collegamento torna neutro e lo stato si rilegge,
 * non prima di {@link RILETTURA_MINIMA_MS} dalla lettura precedente.
 *
 * @param {HTMLAnchorElement | null} [collegamento] il collegamento con {@code data-stato-servizi}
 * @param {typeof fetch} [leggi] funzione di lettura, sostituibile nei test
 */
export async function mostraStatoServizi(collegamento = document.querySelector('a[data-stato-servizi]'),
    leggi = globalThis.fetch) {
    if (!collegamento) return;
    const testo = collegamento.querySelector('[data-stato-testo]');
    const neutro = { testo: testo.textContent, tono: collegamento.dataset.tono };

    const mostra = stato => {
        testo.textContent = (stato ?? neutro).testo;
        collegamento.dataset.tono = (stato ?? neutro).tono;
        if (stato) collegamento.setAttribute('aria-label', PREFISSO + stato.testo.toLowerCase());
        else collegamento.removeAttribute('aria-label');
    };

    const aggiorna = async () => {
        const dati = await leggiDati(collegamento.href, leggi);
        const adesso = Date.now();
        const stato = dati && statoDaMostrare(dati, adesso);
        mostra(stato);
        const scadenza = Date.parse(dati?.validoFinoA);
        if (!stato || !Number.isFinite(scadenza)) return;
        const durata = Math.min(scadenza - adesso, RITARDO_MASSIMO_MS);
        setTimeout(() => {
            mostra(null);
            setTimeout(aggiorna, Math.max(0, RILETTURA_MINIMA_MS - durata));
        }, durata);
    };

    await aggiorna();
}

/** Dati pubblici accanto alla pagina di stato, o {@code null} se non arrivano o non sono leggibili. */
async function leggiDati(pagina, leggi) {
    try {
        const risposta = await leggi(new URL('stato.json', pagina), {
            credentials: 'omit',
            headers: { Accept: 'application/json' },
            signal: AbortSignal.timeout(ATTESA_MASSIMA_MS)
        });
        return risposta.ok ? await risposta.json() : null;
    } catch {
        // Servizio di stato irraggiungibile o risposta illeggibile: lo stato non è noto.
        return null;
    }
}
