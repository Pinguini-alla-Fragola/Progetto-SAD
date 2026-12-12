import { registraErrore } from './registro-errori.js';

/**
 * Contatori della pagina letti dal server, come le comunicazioni da confermare, le richieste nuove del Banco e le
 * notifiche non lette: si rileggono una lettura alla volta, anche con gli aggiornamenti automatici della pagina.
 */

const MASSIMO_MOSTRATO = 99;

/** {@return numero da mostrare: oltre 99 diventa «99+»} */
export function numeroMostrato(numero) {
    return numero > MASSIMO_MOSTRATO ? MASSIMO_MOSTRATO + '+' : String(numero);
}

/**
 * Esegue un aggiornamento alla volta. Una richiesta che arriva durante una lettura non va persa, ma ne accoda
 * un'altra da fare subito dopo, perché la lettura in corso potrebbe essere partita prima della novità. Un contatore
 * è solo un aiuto: se la lettura non riesce, la pagina resta usabile e la causa resta nella console.
 *
 * <p>L'aggiornamento riceve {@code { automatica }} dall'occasione (#441), da passare alle chiamate all'API. Quello
 * accodato è automatico solo se lo erano tutte le richieste che l'hanno chiesto. Un evento del DOM come occasione
 * vale come richiesta di chi usa la pagina.</p>
 *
 * @param {(opzioni: {automatica: boolean}) => Promise<void>} aggiornamento lettura e presentazione del contatore
 * @param {string} contesto che cosa non è riuscito, come apparirà nella console
 * @returns {(occasione?: {automatica?: boolean, rilancia?: boolean}) => Promise<void>} aggiornamento da chiamare a ogni
 *     occasione; con {@code rilancia} un errore torna a chi chiama invece di finire solo nella console
 */
export function inSerie(aggiornamento, contesto) {
    let inCorso = false;
    /** Aggiornamento da ripetere dopo quello in corso, null se nessuno l'ha chiesto. */
    let daRipetere = null;
    return async function aggiorna(occasione) {
        const automatica = occasione?.automatica === true;
        if (inCorso) {
            daRipetere = { automatica: (daRipetere?.automatica ?? true) && automatica };
            return;
        }
        inCorso = true;
        try {
            await aggiornamento({ automatica });
        } catch (causa) {
            // Agli aggiornamenti automatici l'errore torna, perché la lettura si ripeta; agli altri basta la console.
            if (occasione?.rilancia === true) throw causa;
            registraErrore(contesto, causa);
        } finally {
            inCorso = false;
            if (daRipetere) {
                const ripetizione = daRipetere;
                daRipetere = null;
                void aggiorna(ripetizione);
            }
        }
    };
}

/**
 * Mostra un numero accanto a una voce del menu, con il testo per i lettori di schermo; zero lo toglie.
 *
 * @param {HTMLElement} voce voce del menu
 * @param {number} numero valore del contatore
 * @param {string} testoAccessibile cosa conta, letto dai lettori di schermo al posto del numero
 */
export function mostraContatoreVoce(voce, numero, testoAccessibile) {
    voce.querySelector('.contatore-notifiche')?.remove();
    if (!numero) return;
    const crea = tag => (voce.ownerDocument ?? document).createElement(tag);
    const contatore = crea('span');
    contatore.className = 'contatore-notifiche';
    const visibile = crea('span');
    visibile.setAttribute('aria-hidden', 'true');
    visibile.textContent = numeroMostrato(numero);
    const perLettoriSchermo = crea('span');
    perLettoriSchermo.className = 'sr-only';
    perLettoriSchermo.textContent = testoAccessibile;
    contatore.append(visibile, perLettoriSchermo);
    voce.append(contatore);
}
