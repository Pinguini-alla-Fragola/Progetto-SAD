import { el } from './dom.js';

/**
 * Scrive l'esito di un'operazione in un nodo di stato. Con {@code mostraLogin} aggiunge il collegamento
 * per accedere di nuovo, utile quando la sessione è scaduta (401).
 */
export function mostraEsito(nodo, testo, { errore = false, mostraLogin = false } = {}) {
    if (!nodo) return;
    nodo.classList.toggle('picus-errore', errore);
    nodo.replaceChildren();
    if (testo) nodo.append(document.createTextNode(testo));
    if (mostraLogin) {
        const link = el('a', 'Accedi di nuovo', 'btn btn-secondary btn-sm');
        link.href = '/login';
        nodo.append(' ', link);
    }
}

/** Toglie dal modulo i messaggi di errore sui campi e lo stato aria-invalid, lasciando l'esito generale. */
export function pulisciErroriForm(form) {
    for (const errore of form.querySelectorAll('.picus-errore:not(.picus-esito)')) errore.remove();
    for (const campo of form.querySelectorAll('[aria-invalid]')) campo.removeAttribute('aria-invalid');
}

/** Segna il campo come non valido e mostra il messaggio accanto, nella sua etichetta. */
export function mostraErroreSuControllo(controllo, messaggio) {
    if (!controllo) return;
    controllo.setAttribute('aria-invalid', 'true');
    const errore = el('span', messaggio, 'picus-errore');
    errore.setAttribute('role', 'alert');
    (controllo.closest?.('label') ?? controllo.parentElement).append(errore);
}
