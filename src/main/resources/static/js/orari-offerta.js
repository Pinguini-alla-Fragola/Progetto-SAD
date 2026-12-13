/** Orari settimanali per misura. Giorni ISO e orari di Roma in HH:mm, senza conversioni di fuso. */
import { el, pulsante } from './dom.js';

const GIORNI = ['Lunedì', 'Martedì', 'Mercoledì', 'Giovedì', 'Venerdì', 'Sabato', 'Domenica'];

/** Unisce le sovrapposizioni nella sola vista, senza cambiare le fasce modificabili. */
export function intervalliDelGiorno(fasce, giorno) {
    const uniti = [];
    const ordinati = fasce.filter(f => f.giorno === giorno).sort((a, b) => a.inizio.localeCompare(b.inizio));
    for (const fascia of ordinati) {
        const ultimo = uniti.at(-1);
        if (!ultimo || ultimo.fine <= fascia.inizio) uniti.push({ ...fascia });
        else if (fascia.fine > ultimo.fine) ultimo.fine = fascia.fine;
    }
    return uniti;
}

/** Una riga per giorno, conservando la pausa tra aperture distinte. */
export function riepilogoOrari(fasce) {
    if (!fasce?.length) return el('span', 'Orari da completare', 'orari-mancanti');
    const vista = el('div', null, 'orari-riepilogo');
    for (const [indice, nome] of GIORNI.entries()) {
        const intervalli = intervalliDelGiorno(fasce, indice + 1)
            .map(f => `${f.inizio}–${f.fine}`);
        if (intervalli.length) vista.append(el('span', nome + ' ' + intervalli.join(', ')));
    }
    return vista;
}

function campo(etichetta, controllo) {
    const label = el('label', etichetta, 'campo');
    controllo.className = 'form-control';
    controllo.required = true;
    label.append(controllo);
    return label;
}

function aggiungiRiga(righe, fascia = {}) {
    const riga = el('div', null, 'orari-riga');
    const giorno = el('select');
    // Il menu nativo resta nel dialogo modale anche su telefono.
    giorno.dataset.nativo = '';
    giorno.append(new Option('Scegli', ''), ...GIORNI.map((nome, i) => new Option(nome, String(i + 1))));
    giorno.value = String(fascia.giorno ?? '');
    const inizio = el('input');
    const fine = el('input');
    inizio.type = 'time';
    fine.type = 'time';
    inizio.value = fascia.inizio ?? '';
    fine.value = fascia.fine ?? '';
    const errore = el('p', '', 'picus-esito picus-errore');
    errore.setAttribute('role', 'alert');
    const rimuovi = pulsante('Rimuovi fascia', () => {
        riga.remove();
        if (!righe.children.length) aggiungiRiga(righe);
        righe.lastElementChild.querySelector('select').focus();
    }, 'btn btn-ghost btn-ghost-danger btn-sm');
    riga.append(campo('Giorno', giorno), campo('Dalle', inizio), campo('Alle', fine), rimuovi, errore);
    righe.append(riga);
    return giorno;
}

/** Crea lo stesso gruppo di campi per la dichiarazione multipla e la modifica di una singola misura. */
export function moduloOrari(titolo, fasce = []) {
    const gruppo = el('fieldset', null, 'modulo-riquadro orari-misura');
    const righe = el('div');
    gruppo.append(el('legend', titolo), righe,
        pulsante('Aggiungi fascia', () => aggiungiRiga(righe).focus()));
    for (const fascia of fasce.length ? fasce : [{}]) aggiungiRiga(righe, fascia);
    return gruppo;
}

/** Segnala ogni riga incompleta sul posto. L'ora di chiusura è esclusa dall'intervallo. */
export function leggiOrari(gruppo) {
    const fasce = [];
    let primoErrore;
    for (const riga of gruppo.querySelectorAll('.orari-riga')) {
        const giorno = riga.querySelector('select');
        const [inizio, fine] = riga.querySelectorAll('input');
        const campi = [giorno, inizio, fine];
        const vuoto = campi.find(c => !c.value);
        const errato = vuoto ?? (fine.value <= inizio.value ? fine : null);
        for (const campo of campi) campo.setAttribute('aria-invalid', String(campo === errato));
        const esito = riga.querySelector('p');
        esito.textContent = '';
        if (errato) {
            primoErrore ??= errato;
            esito.textContent = vuoto ? 'Indica il giorno e gli orari di inizio e fine.'
                : 'La fine deve essere successiva all’inizio.';
        } else {
            fasce.push({ giorno: Number(giorno.value), inizio: inizio.value, fine: fine.value });
        }
    }
    primoErrore?.focus();
    return primoErrore ? null : fasce;
}

/** La bozza resta nel dialogo anche se la lista sottostante viene riletta in automatico. */
export function modificaOrari(titolo, fasce, salva, allaChiusura) {
    const dialogo = el('dialog', null, 'picus-dialog orari-dialogo');
    dialogo.setAttribute('aria-label', titolo);
    const gruppo = moduloOrari(titolo, fasce);
    const esito = el('p', '', 'picus-esito picus-errore');
    esito.setAttribute('role', 'alert');
    const annulla = pulsante('Annulla', () => dialogo.close());
    function occupato(stato) {
        gruppo.disabled = stato;
        annulla.disabled = stato;
        conferma.disabled = stato;
    }
    const conferma = pulsante('Salva orari', async () => {
        const valori = leggiOrari(gruppo);
        if (!valori) return;
        occupato(true);
        try {
            await salva(valori);
            dialogo.close();
        } catch (causa) {
            esito.textContent = causa.message;
            occupato(false);
        }
    }, 'btn btn-primary');
    const azioni = el('div', null, 'picus-actions');
    azioni.append(annulla, conferma);
    dialogo.append(gruppo, esito, azioni);
    dialogo.addEventListener('cancel', evento => {
        if (conferma.disabled) evento.preventDefault();
    });
    dialogo.addEventListener('close', () => {
        dialogo.remove();
        allaChiusura();
    }, { once: true });
    document.body.append(dialogo);
    dialogo.showModal();
}
