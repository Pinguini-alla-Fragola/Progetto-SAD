/**
 * Campi password: l'occhio mostra o nasconde quanto scritto. Prima dell'invio il campo torna mascherato.
 */

const ICONE = '/img/icons.svg#';

/**
 * Pulsante a occhio accanto a un campo password ({@code aria-controls}): mostra o nasconde quanto scritto. Prima
 * dell'invio il campo torna mascherato, così il browser non conserva la password tra i testi già digitati.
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
    mostra(false);
}

/** Collega tutti i pulsanti a occhio della pagina. */
export function collegaOcchi(radice = document) {
    for (const pulsante of radice.querySelectorAll('button[data-occhio]')) collegaOcchio(pulsante);
}
