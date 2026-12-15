import { el } from './dom.js';

/*
 * Finestra «La sessione è scaduta»: senza un nuovo accesso nessuna azione può riuscire, quindi la pagina lo dice una
 * volta sola, in una finestra di conferma con lo stile di PICUS (confirmation-dialog, dal basso sul telefono).
 */

const ID = 'dialogo-sessione-scaduta';

function costruisci() {
    const dialogo = el('dialog', null, 'picus-dialog confirmation-dialog');
    dialogo.id = ID;
    dialogo.setAttribute('aria-labelledby', `${ID}-titolo`);
    dialogo.setAttribute('aria-describedby', `${ID}-testo`);
    const modulo = el('form');
    modulo.method = 'dialog';
    const titolo = el('h2', 'La sessione è scaduta');
    titolo.id = `${ID}-titolo`;
    const testo = el('p', 'Per sicurezza PICUS ha chiuso la sessione. Accedi di nuovo per continuare.');
    testo.id = `${ID}-testo`;
    const azioni = el('div', null, 'picus-actions');
    const dopo = el('button', 'Più tardi', 'btn btn-secondary');
    dopo.value = 'chiudi';
    const accedi = el('a', 'Accedi di nuovo', 'btn btn-primary');
    accedi.href = '/login';
    azioni.append(dopo, accedi);
    modulo.append(titolo, testo, azioni);
    dialogo.append(modulo);
    document.body.append(dialogo);
    return dialogo;
}

/**
 * Apre la finestra della sessione scaduta, creandola alla prima occorrenza; se è già aperta non fa nulla.
 *
 * @return {HTMLDialogElement|null} la finestra, o null se la pagina non può mostrarla
 */
export function apriSessioneScaduta() {
    if (typeof document === 'undefined' || !document.body || typeof document.createElement !== 'function') return null;
    const dialogo = document.getElementById(ID) ?? costruisci();
    if (!dialogo.open) dialogo.showModal?.();
    return dialogo;
}
