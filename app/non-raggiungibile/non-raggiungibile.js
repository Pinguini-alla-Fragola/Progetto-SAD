// configurazione.js, scritto quando si preparano le app, dà l'indirizzo di PICUS.
// L'app desktop intercetta questa navigazione e riapre la pagina che non si era caricata.
const pulsante = document.getElementById('riprova');

function riprova() {
    pulsante.setAttribute('aria-busy', 'true');
    pulsante.querySelector('span').textContent = 'Riprovo…';
    location.replace(window.PICUS_INDIRIZZO);
}

pulsante.addEventListener('click', riprova);
window.addEventListener('online', riprova);

// La WebView dell'app Android non segnala il ritorno della rete: ogni 5 secondi si prova a raggiungere PICUS.
if (window.PICUS_CONTROLLA_RETE) {
    let inCorso = false;
    setInterval(async () => {
        if (inCorso) {
            return;
        }
        inCorso = true;
        try {
            await fetch(window.PICUS_INDIRIZZO, { mode: 'no-cors', cache: 'no-store' });
            riprova();
        } catch {
            inCorso = false;
        }
    }, 5000);
}
