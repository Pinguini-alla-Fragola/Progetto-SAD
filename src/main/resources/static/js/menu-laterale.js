/** Menu delle pagine fuori dalla dashboard. Il dialog nativo gestisce tastiera, Escape e ritorno del focus. */
const apri = document.getElementById('menu-apri');
const menu = document.getElementById('menu-laterale');

apri.addEventListener('click', () => menu.showModal());
menu.querySelector('[data-chiudi]').addEventListener('click', () => menu.close());
menu.addEventListener('click', evento => {
    // Un clic sullo sfondo arriva al dialog, quello su una voce no.
    if (evento.target === menu) menu.close();
});
// Tornando indietro con il browser la pagina può riapparire com’era: il menu deve essere chiuso.
window.addEventListener('pagehide', () => menu.close());
