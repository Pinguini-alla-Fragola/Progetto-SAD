// Subito dopo il menu: lo apre o lo chiude e segna la sezione attiva, così testata e barra laterale compaiono già
// al loro posto mentre il resto della pagina arriva. Chiave della preferenza e larghezza dello schermo stretto sono
// copie di CHIAVE_MENU e SCHERMO_STRETTO in navigazione.js: uno script classico non può importarle.
(() => {
    const menu = document.getElementById('workspace-sidebar');
    // Come in navigazione.js: dopo le voci del menu laterale, la sezione personale del menu dell'account.
    const voci = [...menu.querySelectorAll('a'), ...document.querySelectorAll('a[data-sezione]')];
    (voci.find(voce => voce.hash === location.hash) ?? voci[0]).setAttribute('aria-current', 'location');
    let aperto = !matchMedia('(max-width: 900px)').matches;
    try { aperto &&= localStorage.getItem('picus.sidebar') !== 'closed'; } catch { /* La preferenza è facoltativa. */ }
    menu.hidden = !aperto;
    document.body.classList.toggle('sidebar-open', aperto);
    document.documentElement.classList.add('menu-pronto');
})();
