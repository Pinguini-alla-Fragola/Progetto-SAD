// Caricato nella testata, prima del contenuto: nasconde le parti che avvio-menu.js e
// prima-vista.js devono ancora preparare.
// Se qualcosa non si carica, la pagina compare comunque alla fine.
document.documentElement.classList.add('in-avvio');
window.addEventListener('load', () => document.documentElement.classList.remove('in-avvio'));
