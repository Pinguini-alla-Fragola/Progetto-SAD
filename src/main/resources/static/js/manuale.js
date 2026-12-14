/** Senza script il manuale è un documento continuo con indice ad ancore. */
export function collegaManuale() {
    const guida = document.querySelector('.guida');
    if (!guida) return;

    const voci = Array.from(guida.querySelectorAll('.manuale-indice a'));
    const capitoli = voci.map(voce => document.getElementById(voce.hash.slice(1)));
    const scelta = guida.querySelector('.guida-indice select');
    const passi = guida.querySelector('.guida-passi');
    for (const voce of voci) scelta.add(new Option(voce.textContent, voce.hash));
    scelta.addEventListener('change', () => { location.hash = scelta.value; });

    function mostra(spostaFocus) {
        const destinazione = document.getElementById(location.hash.slice(1));
        const sezione = destinazione?.closest('.manuale-sezione');
        if (spostaFocus && location.hash && !sezione) return;
        const indice = Math.max(0, capitoli.indexOf(sezione));
        capitoli.forEach((capitolo, i) => {
            capitolo.hidden = i !== indice;
            if (i === indice) voci[i].setAttribute('aria-current', 'page');
            else voci[i].removeAttribute('aria-current');
        });
        scelta.value = voci[indice].hash;
        aggiornaPasso(passi.querySelector('[rel="prev"]'), voci[indice - 1], 'Precedente');
        aggiornaPasso(passi.querySelector('[rel="next"]'), voci[indice + 1], 'Successivo');

        // I vecchi collegamenti ad Archivio, Annullamento e Notifiche ora aprono un dettaglio.
        const dettaglio = sezione && destinazione.closest('details');
        if (dettaglio) dettaglio.open = true;
        if (spostaFocus || dettaglio) {
            const titolo = dettaglio?.querySelector('summary') ?? capitoli[indice].querySelector('h2');
            if (!dettaglio) titolo.tabIndex = -1;
            titolo.focus({ preventScroll: true });
            if (dettaglio) titolo.scrollIntoView({ block: 'center' });
            else window.scrollTo(0, 0);
        }
    }

    mostra(false);
    scelta.parentElement.hidden = false;
    passi.hidden = false;
    guida.classList.add('guida-attiva');
    window.addEventListener('hashchange', () => mostra(true));
    const mappa = guida.querySelector('.guida-esempio');
    if (mappa) collegaEsempio(mappa);
}

function aggiornaPasso(link, voce, direzione) {
    link.hidden = !voce;
    if (!voce) return;
    link.href = voce.hash;
    link.querySelector('span').textContent = voce.textContent;
    link.setAttribute('aria-label', direzione + ', ' + voce.textContent);
}

/** Esempio locale, indipendente dalle richieste e dagli erogatori della sessione. */
export function collegaEsempio(figura) {
    const pulsanti = figura.querySelectorAll('button[aria-controls]');
    const invito = figura.querySelector('#esempio-invito');
    function seleziona(scelto) {
        invito.hidden = Boolean(scelto);
        for (const pulsante of pulsanti) {
            const attivo = pulsante === scelto;
            pulsante.setAttribute('aria-pressed', String(attivo));
            figura.querySelector('#' + pulsante.getAttribute('aria-controls')).hidden = !attivo;
        }
    }
    for (const pulsante of pulsanti) {
        pulsante.addEventListener('click', () => {
            seleziona(pulsante.getAttribute('aria-pressed') === 'true' ? null : pulsante);
        });
    }
    seleziona(null);
}
