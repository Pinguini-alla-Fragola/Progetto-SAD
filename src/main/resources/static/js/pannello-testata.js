/**
 * Pannelli della testata (#378): popover aperti da un pulsante della testata, come il menu dell'account. Il browser
 * li chiude con Esc o con un clic fuori e riporta il focus al pulsante; qui si tengono agganciati sotto il pulsante
 * anche quando la pagina scorre o cambia larghezza, e si chiudono quando si sceglie un collegamento al loro interno.
 */

/**
 * Collega un pannello al pulsante che lo apre ({@code popovertarget} uguale al suo id).
 *
 * @param {HTMLElement} pannello elemento con l'attributo popover
 * @param {Window} finestra finestra della pagina, sostituibile nei test
 */
export function collegaPannelloTestata(pannello, finestra = window) {
    const pulsante = pannello.ownerDocument.querySelector(`[popovertarget="${pannello.id}"]`);
    if (!pulsante) return;
    let fotogramma = 0;

    function posiziona() {
        fotogramma = 0;
        const riquadro = pulsante.getBoundingClientRect();
        pannello.style.setProperty('--pannello-sopra', `${Math.round(riquadro.bottom)}px`);
        pannello.style.setProperty('--pannello-destra', `${Math.round(finestra.innerWidth - riquadro.right)}px`);
    }
    function riposiziona() {
        fotogramma ||= finestra.requestAnimationFrame(posiziona);
    }

    pannello.addEventListener('beforetoggle', evento => {
        const apre = evento.newState === 'open';
        if (apre) posiziona();
        const metodo = apre ? 'addEventListener' : 'removeEventListener';
        finestra[metodo]('scroll', riposiziona, { passive: true });
        finestra[metodo]('resize', riposiziona);
    });
    pannello.addEventListener('click', evento => {
        // Durante la registrazione della lettura il link trattiene il clic, anche sul secondo tocco.
        if (!evento.defaultPrevented && evento.target.closest?.('a[href]')) pannello.hidePopover();
    });
}
