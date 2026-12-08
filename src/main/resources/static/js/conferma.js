/**
 * Dialog di conferma dell'app, con uno schema solo: titolo a domanda, una riga sulle conseguenze, «Indietro» e
 * l'azione col suo nome. Il rosso è solo per ciò che toglie qualcosa. Le azioni che si annullano da sole (salvare,
 * filtrare, chiedere disponibilità) non chiedono conferma. Dialog nativo: tastiera, Escape e focus restano gestiti
 * dal browser; sul telefono il dialog sale dal basso.
 */

/** Progressivo dei dialog aperti, per identificativi diversi anche se due conferme si sovrappongono. */
let progressivo = 0;

/** Conferma della presa in carico, dalla Coda e dal dettaglio della richiesta. */
export function confermaPresaInCarico(opt) {
    return confermaOperazione({
        titolo: 'Prendere in carico la richiesta?',
        testo: (opt ? `La richiesta di ${opt}` : 'La richiesta') + ' passa a Presa in carico: potrai chiedere la disponibilità agli erogatori.',
        azione: 'Prendi in carico'
    });
}

/**
 * Chiede conferma di un'operazione in un dialog nativo e risolve {@code true} solo se si sceglie l'azione.
 *
 * @param {object} conferma
 * @param {string} conferma.titolo domanda del dialog, con il nome di ciò che cambia quando serve
 * @param {string} conferma.testo una riga sulle conseguenze
 * @param {string} conferma.azione verbo del pulsante che conferma, per esempio «Revoca»
 * @param {boolean} [conferma.pericolo] pulsante rosso, per ciò che toglie qualcosa
 * @param {string} [conferma.annulla] testo del pulsante che rinuncia
 * @returns {Promise<boolean>}
 */
export function confermaOperazione({ titolo: domanda, testo: conseguenze, azione, pericolo = false, annulla = 'Indietro' }) {
    const id = 'conferma-' + ++progressivo;
    const dialog = document.createElement('dialog');
    dialog.className = 'picus-dialog confirmation-dialog';
    dialog.setAttribute('aria-labelledby', id + '-titolo');
    dialog.setAttribute('aria-describedby', id + '-testo');
    const titolo = document.createElement('h2');
    titolo.id = id + '-titolo';
    titolo.textContent = domanda;
    const testo = document.createElement('p');
    testo.id = id + '-testo';
    testo.textContent = conseguenze;
    const azioni = document.createElement('div');
    azioni.className = 'picus-actions';
    for (const [etichetta, valore, classe] of [[annulla, 'annulla', 'secondary'], [azione, 'conferma', pericolo ? 'danger' : 'primary']]) {
        const button = document.createElement('button');
        button.type = 'submit';
        button.value = valore;
        button.className = 'btn btn-' + classe;
        button.textContent = etichetta;
        if (valore === 'annulla') button.autofocus = true;
        azioni.append(button);
    }
    // Come gli altri dialog di conferma (annullamento, passkey): un modulo con domanda, conseguenze e pulsanti.
    const form = document.createElement('form');
    form.method = 'dialog';
    form.append(titolo, testo, azioni);
    dialog.append(form);
    document.body.append(dialog);
    return new Promise(resolve => {
        dialog.addEventListener('close', () => {
            const confermata = dialog.returnValue === 'conferma';
            dialog.remove();
            resolve(confermata);
        }, { once: true });
        dialog.showModal();
    });
}
