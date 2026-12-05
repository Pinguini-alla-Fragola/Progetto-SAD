/**
 * Fasce di disponibilità di una misura dell'offerta, lato OPT (#264): elenco, aggiunta, modifica, rimozione
 * e agenda delle prossime quattro settimane. Le regole (ricorrenze, modalità ammesse, limiti) restano del server:
 * qui si raccolgono i dati e si mostrano i suoi esiti accanto ai campi.
 */
import { api } from './area-client.js';
import { confermaOperazione } from './conferma.js';
import { el } from './dom.js';
import { mostraEsito } from './esiti-form.js';
import { MODALITA_FASCIA, descriviPeriodo, descriviRicorrenza, disegnaAgenda, orario, voceFascia } from './fasce.js';

const CADENZE_CON_GIORNO_DEL_MESE = ['MENSILE', 'TRIMESTRALE'];
const oggiARoma = () => new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Rome' }).format(new Date());
// Il server spiega i conflitti (limite di fasce, fascia già presente): il suo testo vale più di quello generico.
const messaggioDi = causa => causa?.messaggioServer || causa?.message || 'Operazione non riuscita. Riprova.';

/** Riassunto di una fascia per elenco, conferme ed etichette dei pulsanti. */
const riassunto = fascia => `${descriviRicorrenza(fascia)}, ${orario(fascia)}`;

function rigaFascia(fascia, { modifica, rimuovi }) {
    const riga = el('li', null, 'fascia-riga');
    const testo = el('div', null, 'fascia-testo');
    testo.append(
        el('strong', descriviRicorrenza(fascia)),
        el('span', `${orario(fascia)} · ${MODALITA_FASCIA[fascia.modalita] ?? fascia.modalita}`),
        el('span', descriviPeriodo(fascia), 'picus-meta')
    );
    const azioni = el('div', null, 'picus-actions');
    for (const [testoAzione, classe, azione] of [['Modifica', 'btn btn-ghost btn-sm', modifica], ['Rimuovi', 'btn btn-ghost btn-ghost-danger btn-sm', rimuovi]]) {
        const pulsante = el('button', testoAzione, classe);
        pulsante.type = 'button';
        pulsante.setAttribute('aria-label', `${testoAzione} la fascia: ${riassunto(fascia)}`);
        pulsante.addEventListener('click', () => azione(fascia, pulsante));
        azioni.append(pulsante);
    }
    riga.append(testo, azioni);
    return riga;
}

/**
 * Apre nel contenitore le fasce della misura, clonando il modello della pagina. Restituisce la promessa
 * del primo caricamento.
 */
export function collegaFasceOpt(contenitore, modello, { optId, misuraId }) {
    contenitore.replaceChildren(modello.content.cloneNode(true));
    const parte = nome => contenitore.querySelector(`[data-fasce-${nome}]`);
    const form = parte('form');
    const esito = parte('esito');
    const esitoForm = parte('form-esito');
    const salva = parte('salva');
    const annulla = parte('annulla');
    const giorni = [...form.querySelectorAll('input[name="giorni"]')];
    const misura = encodeURIComponent(misuraId);
    const opt = encodeURIComponent(optId);
    let fasceCorrenti = [];
    let inModifica = null;
    let occupato = false;

    const aggiornaCadenza = () => {
        const cadenza = form.elements.ricorrenza.value;
        parte('giorni').hidden = cadenza !== 'SETTIMANALE';
        for (const giorno of giorni) giorno.disabled = cadenza !== 'SETTIMANALE';
        parte('giorno-mese').hidden = !CADENZE_CON_GIORNO_DEL_MESE.includes(cadenza);
    };

    const pulisciErrori = () => {
        for (const errore of form.querySelectorAll('[data-errore-campo]')) errore.textContent = '';
        for (const campo of form.querySelectorAll('[aria-invalid]')) campo.removeAttribute('aria-invalid');
    };

    // Ogni campo ha il suo spazio per l'errore; ciò che non appartiene a un campo va nell'esito del modulo.
    const mostraErrori = campi => {
        const altri = [];
        for (const [campo, testo] of Object.entries(campi ?? {})) {
            const spazio = form.querySelector(`[data-errore-campo="${campo}"]`);
            if (!spazio) { altri.push(testo); continue; }
            spazio.textContent = testo;
            for (const controllo of form.querySelectorAll(`[name="${campo}"]`)) controllo.setAttribute('aria-invalid', 'true');
        }
        form.querySelector('[aria-invalid]')?.focus();
        return altri;
    };

    const modoAggiunta = () => {
        inModifica = null;
        form.reset();
        form.elements.dal.value = oggiARoma();
        parte('form-titolo').textContent = 'Aggiungi una fascia';
        salva.textContent = 'Aggiungi fascia';
        annulla.hidden = true;
        pulisciErrori();
        aggiornaCadenza();
    };

    const modoModifica = fascia => {
        modoAggiunta();
        inModifica = fascia.id;
        const { ricorrenza, oraInizio, oraFine, dal, al } = form.elements;
        ricorrenza.value = fascia.ricorrenza;
        for (const giorno of giorni) giorno.checked = fascia.giorni.includes(giorno.value);
        oraInizio.value = fascia.oraInizio;
        oraFine.value = fascia.oraFine;
        dal.value = fascia.dal;
        al.value = fascia.al ?? '';
        parte('form-titolo').textContent = 'Modifica la fascia';
        salva.textContent = 'Salva modifiche';
        annulla.hidden = false;
        aggiornaCadenza();
        mostraEsito(esitoForm, '');
        parte('form-titolo').focus();
    };

    const disegnaFasce = () => {
        parte('elenco').replaceChildren(...fasceCorrenti.map(fascia => rigaFascia(fascia, { modifica: modoModifica, rimuovi })));
        parte('vuoto').hidden = fasceCorrenti.length > 0;
    };

    const disegnaOccorrenze = occorrenze => {
        if (occorrenze.length) disegnaAgenda(parte('agenda'), occorrenze, voceFascia);
        else parte('agenda').replaceChildren(el('p', 'Nessuna fascia nelle prossime quattro settimane.', 'picus-meta'));
    };

    const carica = async () => {
        parte('elenco').setAttribute('aria-busy', 'true');
        try {
            const [fasce, occorrenze] = await Promise.all([
                api(`/api/catalogo/offerte-opt/${opt}/fasce?misuraId=${misura}`),
                api(`/api/catalogo/offerte-opt/${opt}/occorrenze?misuraId=${misura}`)
            ]);
            fasceCorrenti = Array.isArray(fasce) ? fasce : [];
            disegnaFasce();
            disegnaOccorrenze(Array.isArray(occorrenze) ? occorrenze : []);
            form.querySelector('fieldset').disabled = false;
        } catch (causa) {
            mostraEsito(esito, messaggioDi(causa), { errore: true, mostraLogin: causa?.stato === 401 });
        } finally {
            parte('elenco').setAttribute('aria-busy', 'false');
        }
    };

    async function rimuovi(fascia, pulsante) {
        if (occupato) return;
        const confermata = await confermaOperazione({
            titolo: 'Rimuovere questa fascia?', richiesta: riassunto(fascia),
            testo: 'Il Banco non la vedrà più. Gli appuntamenti già confermati restano invariati.',
            azione: 'Rimuovi fascia', pericolo: true
        });
        if (!confermata) { pulsante.focus(); return; }
        occupato = true;
        mostraEsito(esito, 'Rimozione della fascia…');
        try {
            await api(`/api/catalogo/offerte-opt/misure/${misura}/fasce/${encodeURIComponent(fascia.id)}`, { method: 'DELETE' });
            if (inModifica === fascia.id) modoAggiunta();
            await carica();
            mostraEsito(esito, 'Fascia rimossa.');
            parte('elenco-titolo').focus();
        } catch (causa) {
            mostraEsito(esito, messaggioDi(causa), { errore: true, mostraLogin: causa?.stato === 401 });
        } finally {
            occupato = false;
        }
    }

    const corpo = () => {
        const { ricorrenza, oraInizio, oraFine, modalita, dal, al } = form.elements;
        return {
            ricorrenza: ricorrenza.value,
            giorni: ricorrenza.value === 'SETTIMANALE' ? giorni.filter(giorno => giorno.checked).map(giorno => giorno.value) : [],
            oraInizio: oraInizio.value, oraFine: oraFine.value, modalita: modalita.value,
            dal: dal.value, al: al.value || null
        };
    };

    form.addEventListener('change', event => {
        if (event.target.name === 'ricorrenza') aggiornaCadenza();
    });
    annulla.addEventListener('click', () => {
        modoAggiunta();
        parte('elenco-titolo').focus();
    });
    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (occupato) return;
        occupato = true;
        pulisciErrori();
        salva.disabled = true;
        const modifica = inModifica;
        mostraEsito(esitoForm, modifica ? 'Salvataggio della fascia…' : 'Aggiunta della fascia…');
        try {
            const percorso = `/api/catalogo/offerte-opt/misure/${misura}/fasce` + (modifica ? `/${encodeURIComponent(modifica)}` : '');
            await api(percorso, { method: modifica ? 'PUT' : 'POST', body: corpo() });
            modoAggiunta();
            await carica();
            mostraEsito(esitoForm, modifica ? 'Fascia aggiornata.' : 'Fascia aggiunta.');
        } catch (causa) {
            const altri = mostraErrori(causa?.campi);
            mostraEsito(esitoForm, altri.join(' ') || messaggioDi(causa), { errore: true, mostraLogin: causa?.stato === 401 });
        } finally {
            occupato = false;
            salva.disabled = false;
        }
    });

    modoAggiunta();
    return carica();
}
