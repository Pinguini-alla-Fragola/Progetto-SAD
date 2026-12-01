// Subito dopo il menu: lo apre o lo chiude e segna la sezione attiva, così testata e barra laterale compaiono già
// al loro posto mentre il resto della pagina arriva.
(() => {
    const menu = document.getElementById('workspace-sidebar');
    const voci = [...menu.querySelectorAll('a')];
    (voci.find(voce => voce.hash === location.hash) ?? voci[0]).setAttribute('aria-current', 'location');
    let aperto = !matchMedia('(max-width: 900px)').matches;
    try { aperto &&= localStorage.getItem('picus.sidebar') !== 'closed'; } catch { /* La preferenza è facoltativa. */ }
    menu.hidden = !aperto;
    document.body.classList.toggle('sidebar-open', aperto);
    document.documentElement.classList.add('menu-pronto');
})();
