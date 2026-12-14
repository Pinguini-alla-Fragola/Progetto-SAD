// Subito dopo il contenuto: mostra la sezione e la vista indicate dall’indirizzo prima che si vedano.
// Le interazioni restano in area.js e workspace.js, che partono più tardi e confermano lo stesso stato.
(() => {
    // Come VOCI_MENU in navigazione.js: la firma in fondo al menu non è una sezione.
    const voci = [...document.querySelectorAll('#workspace-sidebar a:not(.area-nav-firma)'),
        ...document.querySelectorAll('a[data-sezione]')];
    const attiva = voci.find(voce => voce.hasAttribute('aria-current')) ?? voci[0];
    for (const voce of voci) document.getElementById(voce.hash.slice(1)).hidden = voce !== attiva;
    // Come titoloSezione in navigazione.js: conta solo la prima etichetta della voce.
    document.getElementById('workspace-title').textContent = (attiva.querySelector(':scope > span') ?? attiva).textContent.trim();

    const vista = new URLSearchParams(location.search).get('vista');
    const scheda = [...document.querySelectorAll('[role="tab"][data-vista]')].find(voce => voce.dataset.vista === vista);
    for (const altra of scheda?.parentElement.querySelectorAll('[role="tab"]') ?? []) {
        altra.setAttribute('aria-selected', String(altra === scheda));
        document.getElementById(altra.getAttribute('aria-controls')).hidden = altra !== scheda;
    }

    document.documentElement.classList.remove('in-avvio');
})();
