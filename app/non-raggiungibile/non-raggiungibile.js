// L'app desktop passa l'indirizzo da riaprire nella query; quella mobile lo scrive in configurazione.js.
const indirizzo = new URLSearchParams(location.search).get('indirizzo') || globalThis.PICUS_INDIRIZZO;

function riprova() {
    if (indirizzo) {
        location.replace(indirizzo);
    }
}

document.getElementById('riprova').addEventListener('click', riprova);
globalThis.addEventListener('online', riprova);
