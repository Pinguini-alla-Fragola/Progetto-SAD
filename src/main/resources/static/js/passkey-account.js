/**
 * Passkey nelle impostazioni dell'account (#317): elenco, aggiunta e rimozione. La password resta sempre valida;
 * senza supporto del browser la sezione lo dice e non offre l'aggiunta.
 */
import { el } from './dom.js';
import { mostraEsito } from './esiti-form.js';
import { EVENTI, ascolta } from './eventi-area.js';
import { formattaDataOra } from './formato-data.js';
import { elencoPasskey, messaggioPasskey, passkeySupportate, registraPasskey, rimuoviPasskey } from './passkey.js';

const NON_SUPPORTATE = 'Questo browser non consente di aggiungere passkey. Puoi accedere con la password.';

function dettagli(passkey) {
    const parti = [`Aggiunta il ${formattaDataOra(passkey.creataIl)}`];
    parti.push(passkey.ultimoUsoIl ? `ultimo uso il ${formattaDataOra(passkey.ultimoUsoIl)}` : 'mai usata');
    return parti.join(' · ');
}

/** Chiede la password per una sola operazione e svuota il campo anche dopo Annulla o Esc. */
function confermaIdentita(dialogo, azione, nome, pericolo = false) {
    const form = dialogo.querySelector('form');
    const conferma = form.querySelector('button[type="submit"]');
    dialogo.querySelector('h2').textContent = azione;
    dialogo.querySelector('[data-passkey-nome]').textContent = nome;
    dialogo.querySelector('[data-passkey-avviso-rimozione]').hidden = !pericolo;
    conferma.textContent = azione;
    conferma.classList.toggle('btn-danger', pericolo);
    conferma.classList.toggle('btn-primary', !pericolo);
    dialogo.returnValue = '';
    return new Promise(resolve => {
        dialogo.addEventListener('close', () => {
            const password = dialogo.returnValue === 'conferma' ? form.elements.password.value : null;
            form.reset();
            resolve(password);
        }, { once: true });
        dialogo.showModal();
    });
}

export function collegaPasskeyAccount(sezione) {
    const parte = nome => sezione.querySelector(`[data-passkey-${nome}]`);
    const elenco = parte('elenco');
    const vuoto = parte('vuoto');
    const form = parte('form');
    const esito = parte('esito');
    const dialogo = parte('conferma');
    dialogo.querySelector('[data-annulla]').addEventListener('click', () => dialogo.close());
    const aggiungi = form.querySelector('button[type="submit"]');
    let occupato = true;

    async function rimuovi(passkey, pulsante) {
        if (occupato) return;
        const password = await confermaIdentita(dialogo, 'Rimuovi passkey', passkey.etichetta, true);
        if (password === null) { pulsante.focus(); return; }
        await esegui('Rimozione della passkey…', () => rimuoviPasskey(passkey.id, password), 'Passkey rimossa.');
    }

    function riga(passkey) {
        const voce = el('li', null, 'passkey-riga');
        const testo = el('div', null, 'passkey-testo');
        testo.append(el('strong', passkey.etichetta), el('span', dettagli(passkey), 'picus-meta'));
        const pulsante = el('button', 'Rimuovi', 'btn btn-ghost btn-ghost-danger btn-sm');
        pulsante.type = 'button';
        pulsante.setAttribute('aria-label', `Rimuovi la passkey ${passkey.etichetta}`);
        pulsante.addEventListener('click', () => rimuovi(passkey, pulsante));
        voce.append(testo, pulsante);
        return voce;
    }

    async function carica(riuscita = '') {
        elenco.setAttribute('aria-busy', 'true');
        try {
            const voci = await elencoPasskey();
            elenco.replaceChildren(...voci.map(riga));
            vuoto.hidden = voci.length > 0;
            if (riuscita) mostraEsito(esito, riuscita);
        } catch (causa) {
            mostraEsito(esito, `${riuscita} Elenco non aggiornato. ${causa.message}`.trim(),
                { errore: true, mostraLogin: causa?.stato === 401 });
        } finally {
            elenco.setAttribute('aria-busy', 'false');
        }
    }

    /** Un'operazione alla volta: l'esito resta accanto alla sezione e l'elenco si rilegge dal server. */
    async function esegui(attesa, operazione, riuscita) {
        occupato = true;
        aggiungi.disabled = true;
        mostraEsito(esito, attesa);
        try {
            await operazione();
            await carica(riuscita);
            esito.focus();
            return true;
        } catch (causa) {
            mostraEsito(esito, messaggioPasskey(causa), { errore: causa?.name !== 'NotAllowedError', mostraLogin: causa?.stato === 401 });
            return false;
        } finally {
            occupato = false;
            aggiungi.disabled = !passkeySupportate('create');
        }
    }

    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (occupato) return;
        const nome = form.elements.etichetta.value.trim();
        const password = await confermaIdentita(dialogo, 'Aggiungi passkey', nome || 'La passkey si chiamerà «Passkey».');
        if (password === null) return;
        if (await esegui('Conferma con il dispositivo…', () => registraPasskey(nome, password), 'Passkey aggiunta.')) form.reset();
    });

    aggiungi.disabled = true;
    if (!passkeySupportate('create')) mostraEsito(esito, NON_SUPPORTATE);
    return leggiQuandoSbloccate(sezione, carica).finally(() => {
        occupato = false;
        aggiungi.disabled = !passkeySupportate('create');
    });
}

/**
 * Il Banco tiene le passkey tra le impostazioni protette e il server le elenca solo a impostazioni sbloccate: lì
 * l'elenco si legge a ogni sblocco, anche di una pagina arrivata già sbloccata, e dopo «Blocca ora» o la chiusura per
 * inattività si rilegge al nuovo sblocco. Altrove, e senza protezione configurata, si legge subito.
 *
 * @returns {Promise<void>} la prima lettura
 */
function leggiQuandoSbloccate(sezione, leggi) {
    const documento = sezione.ownerDocument;
    const protetta = sezione.closest('[data-impostazioni-contenuto]')
        && documento.querySelector('[data-sblocco-impostazioni]');
    if (!protetta) return leggi();
    return new Promise(risolvi => ascolta(EVENTI.IMPOSTAZIONI_SBLOCCATE, () => risolvi(leggi()), { documento }));
}

for (const sezione of document.querySelectorAll('[data-passkey-account]')) void collegaPasskeyAccount(sezione);
