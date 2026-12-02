/**
 * Interruttore di una riga espandibile. Il pulsante mostra solo una freccia, ma il suo overlay copre
 * l'intera intestazione (che deve avere position: relative): basta toccare la riga per aprirla.
 *
 * @param {HTMLElement} dettaglio contenitore del dettaglio, con id già assegnato
 * @param {string} titolo nome della riga, per l'etichetta accessibile
 * @param {() => unknown} [alApri] chiamata a ogni apertura; il suo valore è restituito dal click
 */
export function interruttoreDettaglio(dettaglio, titolo, alApri) {
    const toggle = document.createElement('button');
    toggle.type = 'button';
    toggle.className = 'btn btn-secondary btn-sm riga-toggle';
    toggle.setAttribute('aria-controls', dettaglio.id);
    const aggiorna = () => {
        toggle.textContent = dettaglio.hidden ? 'Apri' : 'Chiudi';
        toggle.setAttribute('aria-expanded', String(!dettaglio.hidden));
        toggle.setAttribute('aria-label', `${toggle.textContent} ${titolo}`);
    };
    aggiorna();
    toggle.addEventListener('click', () => {
        dettaglio.hidden = !dettaglio.hidden;
        aggiorna();
        if (!dettaglio.hidden) return alApri?.();
    });
    return toggle;
}
