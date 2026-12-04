/**
 * Mostra un <select> breve come gruppo di scelte sempre visibili. Il <select> resta nel modulo, nascosto, e conserva
 * nome, valore ed eventi: chi legge il modulo non si accorge della differenza. Senza JavaScript resta il <select>.
 *
 * data-scelte="segmenti" affianca le voci; data-scelte="schede" le mostra come riquadri con la descrizione presa da
 * data-descrizione di ogni <option>. Dopo un cambio di valore da codice va inviato l'evento «scelte:aggiorna».
 */
let progressivo = 0;

export function collegaScelte(select) {
    if (select.dataset.scelteAttive) return;
    select.dataset.scelteAttive = 'true';
    const nome = 'scelta-' + ++progressivo;
    const gruppo = document.createElement('div');
    gruppo.className = 'scelte scelte-' + select.dataset.scelte;
    gruppo.setAttribute('role', 'radiogroup');
    const etichetta = select.id && document.querySelector(`label[for="${select.id}"]`);
    if (etichetta) {
        etichetta.id ||= select.id + '-etichetta';
        gruppo.setAttribute('aria-labelledby', etichetta.id);
        etichetta.addEventListener('click', () => gruppo.querySelector('input:checked')?.focus());
    } else if (select.getAttribute('aria-label')) {
        gruppo.setAttribute('aria-label', select.getAttribute('aria-label'));
    }

    function aggiorna() {
        for (const voce of gruppo.querySelectorAll('input')) {
            voce.checked = voce.value === select.value;
            voce.disabled = select.disabled;
        }
    }

    function costruisci() {
        gruppo.replaceChildren(...Array.from(select.options, opzione => {
            const voce = document.createElement('label');
            voce.className = 'scelta';
            const radio = document.createElement('input');
            radio.type = 'radio';
            radio.name = nome;
            radio.value = opzione.value;
            // Fuori dal modulo: i dati inviati restano quelli del <select>.
            radio.setAttribute('form', '');
            radio.addEventListener('change', evento => {
                evento.stopPropagation();
                select.value = radio.value;
                select.dispatchEvent(new Event('input', { bubbles: true }));
                select.dispatchEvent(new Event('change', { bubbles: true }));
            });
            radio.addEventListener('input', evento => evento.stopPropagation());
            const testo = document.createElement('span');
            testo.className = 'scelta-testo';
            const titolo = document.createElement('strong');
            titolo.textContent = opzione.textContent;
            testo.append(titolo);
            if (opzione.dataset.descrizione) {
                const descrizione = document.createElement('span');
                descrizione.textContent = opzione.dataset.descrizione;
                testo.append(descrizione);
            }
            voce.append(radio, testo);
            return voce;
        }));
        aggiorna();
    }

    select.hidden = true;
    select.after(gruppo);
    select.addEventListener('change', aggiorna);
    select.addEventListener('scelte:aggiorna', aggiorna);
    select.form?.addEventListener('reset', () => setTimeout(aggiorna));
    new MutationObserver(costruisci).observe(select, { childList: true });
    new MutationObserver(aggiorna).observe(select, { attributes: true, attributeFilter: ['disabled'] });
    costruisci();
}

/** Arricchisce ogni select[data-scelte] dentro la radice. */
export function collegaTutteLeScelte(radice = document) {
    for (const select of radice.querySelectorAll('select[data-scelte]')) collegaScelte(select);
}
