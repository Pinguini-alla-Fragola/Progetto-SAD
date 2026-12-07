import { registraErrore } from './registro-errori.js';

/**
 * Contatori della pagina letti dal server, come le comunicazioni da confermare, le richieste nuove del Banco e le
 * notifiche non lette: si rileggono una lettura alla volta e quando la scheda del browser torna visibile.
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
 * @param {() => Promise<void>} aggiornamento lettura e presentazione del contatore
 * @param {string} contesto che cosa non è riuscito, come apparirà nella console
 * @returns {() => Promise<void>} aggiornamento da chiamare a ogni occasione
 */
export function inSerie(aggiornamento, contesto) {
    let inCorso = false;
    let daRipetere = false;
    return async function aggiorna() {
        if (inCorso) {
            daRipetere = true;
            return;
        }
        inCorso = true;
        try {
            await aggiornamento();
        } catch (causa) {
            registraErrore(contesto, causa);
        } finally {
            inCorso = false;
            if (daRipetere) {
                daRipetere = false;
                void aggiorna();
            }
        }
    };
}

/**
 * Richiama l'aggiornamento quando la scheda del browser torna visibile o la pagina torna dalla cache del browser.
 *
 * @param {() => unknown} aggiorna aggiornamento da richiamare
 * @param {Document} documento pagina da osservare
 */
export function quandoTornaVisibile(aggiorna, documento = document) {
    documento.addEventListener('visibilitychange', () => {
        if (documento.visibilityState === 'visible') void aggiorna();
    });
    documento.defaultView?.addEventListener('pageshow', evento => {
        if (evento.persisted) void aggiorna();
    });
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
