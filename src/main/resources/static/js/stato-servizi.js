/**
 * Collegamento «Stato dei servizi» della pagina di accesso: legge lo stato complessivo dai dati pubblici del servizio
 * di stato ({@code stato.json} accanto alla pagina collegata) e lo mostra con un pallino colorato. Se i dati non
 * arrivano o sono scaduti il collegamento resta neutro e porta comunque alla pagina di stato.
 */

export const ATTESA_MASSIMA_MS = 5000;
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
 * pagina: un errore lascia il collegamento com'è.
 *
 * @param {HTMLAnchorElement | null} [collegamento] il collegamento con {@code data-stato-servizi}
 * @param {typeof fetch} [leggi] funzione di lettura, sostituibile nei test
 */
export async function mostraStatoServizi(collegamento = document.querySelector('a[data-stato-servizi]'),
    leggi = globalThis.fetch) {
    if (!collegamento) return;
    try {
        const risposta = await leggi(new URL('stato.json', collegamento.href), {
            credentials: 'omit',
            headers: { Accept: 'application/json' },
            signal: AbortSignal.timeout(ATTESA_MASSIMA_MS)
        });
        const stato = risposta.ok ? statoDaMostrare(await risposta.json()) : null;
        if (!stato) return;
        collegamento.querySelector('[data-stato-testo]').textContent = stato.testo;
        collegamento.setAttribute('aria-label', PREFISSO + stato.testo.toLowerCase());
        collegamento.dataset.tono = stato.tono;
    } catch {
        // Servizio di stato irraggiungibile o risposta illeggibile: il collegamento resta neutro.
    }
}
