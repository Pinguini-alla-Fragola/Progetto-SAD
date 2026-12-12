/**
 * Campi password delle pagine di accesso e di attivazione: l'occhio mostra o nasconde quanto scritto, la barra dice
 * quanto è robusta una nuova password e la conferma segnala mentre si scrive se le due password coincidono.
 */

export const LUNGHEZZA_MINIMA = 12;
/** Oltre questo numero di byte il server rifiuta la password: BCrypt ignorerebbe il resto. */
const BYTE_MASSIMI = 72;
const CARATTERI_DIVERSI_MINIMI = 5;
const ETICHETTE = ['', 'debole', 'sufficiente', 'buona', 'ottima'];
/** Minuscole, maiuscole, cifre e ogni altro segno, spazio compreso. */
const TIPI_DI_CARATTERE = [/\p{Ll}/u, /\p{Lu}/u, /\p{Nd}/u, /[^\p{L}\p{Nd}]/u];
const ICONE = '/img/icons.svg#';

/**
 * Robustezza indicativa di una nuova password, da 0 (vuota) a 4. Decide il server, che chiede almeno 12 caratteri,
 * al massimo 72 byte e una password non tra le più comuni: la barra aiuta a sceglierla e non blocca l'invio.
 *
 * @param {string} testo password scritta
 * @returns {{livello: number, etichetta: string, nota: string}} livello, parola che lo descrive e nota a lato
 */
export function valutaPassword(testo) {
    const caratteri = [...testo];
    const minimo = `almeno ${LUNGHEZZA_MINIMA} caratteri`;
    if (caratteri.length === 0) return { livello: 0, etichetta: '', nota: minimo };
    if (caratteri.length < LUNGHEZZA_MINIMA) {
        return { livello: 1, etichetta: ETICHETTE[1], nota: `${caratteri.length} di ${LUNGHEZZA_MINIMA} caratteri` };
    }
    if (new TextEncoder().encode(testo).length > BYTE_MASSIMI) {
        return { livello: 1, etichetta: 'troppo lunga', nota: `al massimo ${BYTE_MASSIMI} byte` };
    }
    if (new Set(caratteri).size < CARATTERI_DIVERSI_MINIMI) {
        return { livello: 1, etichetta: ETICHETTE[1], nota: 'pochi caratteri diversi' };
    }
    const punti = TIPI_DI_CARATTERE.filter(tipo => tipo.test(testo)).length
        + Number(caratteri.length >= 16) + Number(caratteri.length >= 20);
    const livello = 2 + Number(punti >= 3) + Number(punti >= 5);
    return { livello, etichetta: ETICHETTE[livello], nota: minimo };
}

/**
 * Pulsante a occhio accanto a un campo password ({@code aria-controls}): mostra o nasconde quanto scritto. Prima
 * dell'invio il campo torna mascherato, così il browser non conserva la password tra i testi già digitati; torna
 * mascherato anche quando il modulo si svuota, per esempio alla chiusura di una finestra.
 *
 * @param {HTMLButtonElement} pulsante pulsante con {@code aria-controls} e un'icona {@code <use>}
 */
export function collegaOcchio(pulsante) {
    const campo = document.getElementById(pulsante.getAttribute('aria-controls'));
    if (!campo) return;
    const icona = pulsante.querySelector('use');
    const mostra = visibile => {
        campo.type = visibile ? 'text' : 'password';
        pulsante.setAttribute('aria-pressed', String(visibile));
        icona?.setAttribute('href', ICONE + (visibile ? 'eye-off' : 'eye'));
    };
    pulsante.addEventListener('click', () => mostra(campo.type === 'password'));
    campo.form?.addEventListener('submit', () => mostra(false));
    campo.form?.addEventListener('reset', () => mostra(false));
    mostra(false);
}

/** Collega tutti i pulsanti a occhio della pagina. */
export function collegaOcchi(radice = document) {
    for (const pulsante of radice.querySelectorAll('button[data-occhio]')) collegaOcchio(pulsante);
}

/**
 * Barra della robustezza sotto il campo della nuova password: livello in {@code data-livello}, parola e nota a lato.
 *
 * @param {HTMLInputElement} campo nuova password
 * @param {HTMLElement} riquadro contenitore con {@code [data-robustezza]} e {@code [data-robustezza-nota]}
 * @returns {() => void} aggiorna la barra, per esempio dopo aver svuotato il modulo
 */
export function collegaRobustezza(campo, riquadro) {
    const parola = riquadro.querySelector('[data-robustezza]');
    const nota = riquadro.querySelector('[data-robustezza-nota]');
    const aggiorna = () => {
        const { livello, etichetta, nota: testoNota } = valutaPassword(campo.value);
        riquadro.dataset.livello = String(livello);
        parola.textContent = etichetta;
        parola.parentElement.hidden = livello === 0;
        nota.textContent = testoNota;
    };
    campo.addEventListener('input', aggiorna);
    aggiorna();
    return aggiorna;
}

/**
 * Conferma della password: mentre si scrive dice se le due password coincidono e, se non coincidono, il modulo non
 * si invia e il browser lo segnala sul campo di conferma.
 *
 * @param {HTMLInputElement} password nuova password
 * @param {HTMLInputElement} conferma password ripetuta
 * @param {HTMLElement} esito riga con un'icona {@code <use>} e il testo in {@code [data-verifica]}
 * @returns {() => boolean} aggiorna la riga e dice se le password coincidono
 */
export function collegaConferma(password, conferma, esito) {
    const icona = esito.querySelector('use');
    const testo = esito.querySelector('[data-verifica]');
    const aggiorna = () => {
        const scritta = conferma.value !== '';
        const coincidono = password.value === conferma.value;
        esito.hidden = !scritta;
        esito.dataset.esito = coincidono ? 'ok' : 'no';
        icona?.setAttribute('href', ICONE + (coincidono ? 'check' : 'close'));
        testo.textContent = coincidono ? 'Le due password coincidono' : 'Le due password non coincidono';
        conferma.setCustomValidity(scritta && !coincidono ? 'Le due password non coincidono.' : '');
        if (scritta && !coincidono) conferma.setAttribute('aria-invalid', 'true');
        else conferma.removeAttribute('aria-invalid');
        return coincidono;
    };
    password.addEventListener('input', aggiorna);
    conferma.addEventListener('input', aggiorna);
    aggiorna();
    return aggiorna;
}
