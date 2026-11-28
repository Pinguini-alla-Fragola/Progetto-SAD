export function collegaSchermoIntero(sezione, pulsante, dialogo, signal) {
    if (!pulsante || !dialogo) return;

    const documento = sezione.ownerDocument;
    const testo = pulsante.querySelector('span');
    const vistaEspansaDisponibile = typeof dialogo.showModal === 'function';
    let espansa = false;
    let inCorso = false;

    function sincronizza() {
        const primaEspansa = espansa;
        espansa = documento.fullscreenElement === sezione || dialogo.open === true;
        testo.textContent = espansa ? 'Esci da schermo intero' : 'Schermo intero';
        if (primaEspansa && !espansa) pulsante.focus({ preventScroll: true });
    }

    function ripristinaPosizione() {
        if (sezione.parentNode === dialogo) dialogo.parentNode.insertBefore(sezione, dialogo);
        sincronizza();
    }

    documento.addEventListener('fullscreenchange', sincronizza, { signal });
    dialogo.addEventListener('close', ripristinaPosizione, { signal });
    pulsante.addEventListener('click', async () => {
        if (inCorso) return;
        inCorso = true;
        try {
            if (dialogo.open) {
                dialogo.close();
                return;
            }
            if (documento.fullscreenElement === sezione) {
                await documento.exitFullscreen().catch(() => {});
                return;
            }
            if (documento.fullscreenEnabled && sezione.requestFullscreen) {
                try {
                    await sezione.requestFullscreen();
                    return;
                } catch {
                    // La vista espansa resta disponibile se il browser nega lo schermo intero.
                }
            }
            if (!vistaEspansaDisponibile) return;
            dialogo.append(sezione);
            try {
                dialogo.showModal();
                pulsante.focus({ preventScroll: true });
            } catch {
                ripristinaPosizione();
            }
        } finally {
            inCorso = false;
            if (sezione.parentNode !== dialogo || dialogo.open) sincronizza();
        }
    }, { signal });

    pulsante.hidden = !documento.fullscreenEnabled && !vistaEspansaDisponibile;
    sincronizza();
}
