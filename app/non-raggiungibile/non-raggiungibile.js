// configurazione.js, scritto quando si preparano le app, dà l'indirizzo di PICUS.
// L'app desktop intercetta questa navigazione e riapre la pagina che non si era caricata.
function riprova() {
    location.replace(globalThis.PICUS_INDIRIZZO);
}

document.getElementById('riprova').addEventListener('click', riprova);
globalThis.addEventListener('online', riprova);
