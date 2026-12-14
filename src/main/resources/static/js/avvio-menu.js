// Subito dopo il menu: lo apre o lo chiude e segna la sezione attiva, così testata e barra laterale compaiono già
// al loro posto mentre il resto della pagina arriva. Chiave della preferenza, larghezza dello schermo stretto e voci
// delle sezioni sono copie di CHIAVE_MENU, SCHERMO_STRETTO e VOCI_MENU in navigazione.js: uno script classico non può
// importarle.
(() => {
    const menu = document.getElementById('workspace-sidebar');
    // Come in navigazione.js: dopo le voci del menu laterale, la sezione personale del menu dell'account.
    const voci = [...menu.querySelectorAll('a:not(.area-nav-firma)'), ...document.querySelectorAll('a[data-sezione]')];
    const aperta = voci.find(voce => voce.hash === location.hash) ?? voci[0];
    aperta.setAttribute('aria-current', 'location');
    // Sul telefono la stessa sezione si vede aperta nella barra in basso, come la segna poi barra-schede.js.
    for (const voce of document.querySelectorAll('.barra-schede a')) {
        if ((voce.dataset.sezioni ?? voce.hash.slice(1)).split(' ').includes(aperta.hash.slice(1))) {
            voce.setAttribute('aria-current', 'page');
        }
    }
    let aperto = !matchMedia('(max-width: 900px)').matches;
    try { aperto &&= localStorage.getItem('picus.sidebar') !== 'closed'; } catch { /* La preferenza è facoltativa. */ }
    menu.hidden = !aperto;
    document.body.classList.toggle('sidebar-open', aperto);
    document.documentElement.classList.add('menu-pronto');
})();
