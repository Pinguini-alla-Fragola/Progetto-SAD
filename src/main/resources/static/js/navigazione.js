/**
 * Navigazione tra le sezioni della dashboard: mostra il pannello dell'hash corrente, aggiorna la cronologia
 * ai clic sul menu laterale e porta il focus sul pannello aperto.
 */
export function collegaNavigazioneSezioni(doc = document) {
    const byId = id => doc.getElementById(id);
    const sezioni = Array.from(doc.querySelectorAll('.area-nav a'), link => ({
        link, pannello: byId(link.hash.slice(1))
    }));
    function selezionaSezione(hash) {
        const attiva = sezioni.find(sezione => sezione.link.hash === hash) || sezioni[0];
        for (const sezione of sezioni) {
            sezione.pannello.hidden = sezione !== attiva;
            if (sezione === attiva) sezione.link.setAttribute('aria-current', 'location');
            else sezione.link.removeAttribute('aria-current');
        }
        return attiva.pannello;
    }
    selezionaSezione(location.hash);
    window.addEventListener('hashchange', () => selezionaSezione(location.hash));
    doc.querySelector('.skip-link').addEventListener('click', event => {
        event.preventDefault();
        byId('contenuto').focus();
    });
    for (const { link } of sezioni) {
        link.addEventListener('click', event => {
            if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
            event.preventDefault();
            if (link.hash !== location.hash) history.pushState(null, '', link.hash);
            const pannello = selezionaSezione(link.hash);
            pannello.focus({ preventScroll: true });
            if (pannello.getBoundingClientRect().top < 0) window.scrollTo(0, 0);
        });
    }
}
