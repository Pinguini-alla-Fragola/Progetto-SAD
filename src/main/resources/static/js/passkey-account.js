/**
 * Passkey nelle impostazioni dell'account (#317): elenco, aggiunta e rimozione. La password resta sempre valida;
 * senza supporto del browser la sezione lo dice e non offre l'aggiunta.
 */
import { confermaOperazione } from './conferma.js';
import { el } from './dom.js';
import { mostraEsito } from './esiti-form.js';
import { EVENTI, ascolta } from './eventi-area.js';
import { formattaDataOra } from './formato-data.js';
import { elencoPasskey, messaggioPasskey, passkeySupportate, registraPasskey, rimuoviPasskey } from './passkey.js';

const NON_SUPPORTATE = 'Questo browser non supporta le passkey: continua ad accedere con la password.';

function dettagli(passkey) {
    const parti = [`Aggiunta il ${formattaDataOra(passkey.creataIl)}`];
    parti.push(passkey.ultimoUsoIl ? `ultimo uso il ${formattaDataOra(passkey.ultimoUsoIl)}` : 'mai usata');
    return parti.join(' · ');
}

export function collegaPasskeyAccount(sezione) {
    const parte = nome => sezione.querySelector(`[data-passkey-${nome}]`);
    const elenco = parte('elenco');
    const vuoto = parte('vuoto');
    const form = parte('form');
    const esito = parte('esito');
    const etichetta = form.elements.etichetta;
    const aggiungi = form.querySelector('button[type="submit"]');
    let occupato = false;

    async function rimuovi(passkey, pulsante) {
        if (occupato) return;
        const confermata = await confermaOperazione({
            titolo: 'Rimuovere questa passkey?', richiesta: passkey.etichetta,
            testo: 'Non potrai più usarla per accedere. La password e le altre passkey restano valide.',
            azione: 'Rimuovi passkey', pericolo: true
        });
        if (!confermata) { pulsante.focus(); return; }
        await esegui('Rimozione della passkey…', () => rimuoviPasskey(passkey.id), 'Passkey rimossa.');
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

    async function carica() {
        elenco.setAttribute('aria-busy', 'true');
        try {
            const passkey = await elencoPasskey();
            const voci = Array.isArray(passkey) ? passkey : [];
            elenco.replaceChildren(...voci.map(riga));
            vuoto.hidden = voci.length > 0;
        } catch (causa) {
            mostraEsito(esito, causa.message, { errore: true, mostraLogin: causa?.stato === 401 });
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
            await carica();
            mostraEsito(esito, riuscita);
            esito.focus();
            return true;
        } catch (causa) {
            mostraEsito(esito, messaggioPasskey(causa), { errore: causa?.name !== 'NotAllowedError', mostraLogin: causa?.stato === 401 });
            return false;
        } finally {
            occupato = false;
            aggiungi.disabled = !passkeySupportate();
        }
    }

    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (occupato) return;
        const nome = etichetta.value.trim();
        if (!nome) {
            etichetta.setAttribute('aria-invalid', 'true');
            etichetta.setAttribute('aria-describedby', esito.id);
            mostraEsito(esito, 'Dai un nome alla passkey, per riconoscerla in questo elenco.', { errore: true });
            etichetta.focus();
            return;
        }
        if (await esegui('Conferma con il dispositivo…', () => registraPasskey(nome), 'Passkey aggiunta.')) form.reset();
    });
    etichetta.addEventListener('input', () => {
        etichetta.removeAttribute('aria-invalid');
        etichetta.removeAttribute('aria-describedby');
    });

    if (!passkeySupportate()) {
        aggiungi.disabled = true;
        mostraEsito(esito, NON_SUPPORTATE);
    }
    return leggiQuandoSbloccate(sezione, carica);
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
