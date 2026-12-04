/**
 * Aggiunge la ricerca agli elenchi di caselle lunghi. Le voci nascoste dalla ricerca restano selezionate e il numero
 * delle scelte è sempre visibile. Vale per ogni .picus-choices con data-cerca, anche se le voci arrivano più tardi.
 */
export function collegaRicercaScelte(elenco) {
    if (elenco.dataset.cercaAttiva) return;
    elenco.dataset.cercaAttiva = 'true';
    const barra = document.createElement('div');
    barra.className = 'scelte-cerca';
    const etichetta = document.createElement('label');
    etichetta.className = 'list-search';
    const nome = document.createElement('span');
    nome.className = 'sr-only';
    nome.textContent = elenco.dataset.cerca;
    const ricerca = document.createElement('input');
    ricerca.type = 'search';
    ricerca.className = 'form-control';
    ricerca.placeholder = elenco.dataset.cerca;
    ricerca.autocomplete = 'off';
    // La ricerca non fa parte dei dati del modulo.
    ricerca.setAttribute('form', '');
    etichetta.append(nome, ricerca);
    const conteggio = document.createElement('span');
    conteggio.className = 'scelte-conteggio';
    conteggio.setAttribute('role', 'status');
    barra.append(etichetta, conteggio);
    const vuoto = document.createElement('p');
    vuoto.className = 'scelte-vuoto';
    vuoto.textContent = 'Nessun risultato.';
    elenco.before(barra);
    elenco.after(vuoto);

    const normalizza = testo => testo.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLocaleLowerCase('it').trim();

    function aggiorna() {
        const voci = [...elenco.children].filter(voce => voce.querySelector('input[type="checkbox"]'));
        const parole = normalizza(ricerca.value).split(/\s+/).filter(Boolean);
        for (const voce of voci) {
            const testo = normalizza(voce.textContent);
            voce.hidden = !parole.every(parola => testo.includes(parola));
        }
        const scelte = voci.filter(voce => voce.querySelector('input').checked).length;
        conteggio.textContent = scelte === 1 ? '1 selezionata' : scelte + ' selezionate';
        if (elenco.dataset.genere === 'm') conteggio.textContent = scelte === 1 ? '1 selezionato' : scelte + ' selezionati';
        barra.hidden = !voci.length;
        vuoto.hidden = !voci.length || voci.some(voce => !voce.hidden);
    }

    ricerca.addEventListener('input', evento => { evento.stopPropagation(); aggiorna(); });
    ricerca.addEventListener('change', evento => evento.stopPropagation());
    ricerca.addEventListener('keydown', evento => { if (evento.key === 'Enter') evento.preventDefault(); });
    elenco.addEventListener('change', aggiorna);
    elenco.closest('form')?.addEventListener('reset', () => setTimeout(() => { ricerca.value = ''; aggiorna(); }));
    new MutationObserver(() => { ricerca.value = ''; aggiorna(); }).observe(elenco, { childList: true });
    aggiorna();
}

/** Aggiunge la ricerca a ogni elenco di scelte .picus-choices[data-cerca] dentro la radice. */
export function collegaRicercheScelte(radice = document) {
    for (const elenco of radice.querySelectorAll('.picus-choices[data-cerca]')) collegaRicercaScelte(elenco);
}
