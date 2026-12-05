/**
 * Fasce di disponibilità di una misura dell'offerta, lato OPT (#264): elenco, aggiunta, modifica, rimozione
 * e agenda delle prossime quattro settimane. Le regole (ricorrenze, modalità ammesse, limiti) restano del server:
 * qui si anticipano solo gli errori evidenti, con gli stessi testi, e si mostrano i suoi esiti accanto ai campi.
 */
import { api } from './area-client.js';
import { confermaOperazione } from './conferma.js';
import { el } from './dom.js';
import { mostraEsito } from './esiti-form.js';
import {
    MODALITA_FASCIA, descriviPeriodo, descriviRicorrenza, disegnaOccorrenze, modalitaUnica, occorrenzeDi, orario,
    testoOccorrenza
} from './fasce.js';

const CADENZE_CON_GIORNO_DEL_MESE = ['MENSILE', 'TRIMESTRALE'];
/** Occorrenze mostrate subito nell'agenda: le altre si aprono con «Mostra tutte». */
const OCCORRENZE_VISIBILI = 12;
const oggiARoma = () => new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Rome' }).format(new Date());
// Il server spiega i conflitti (limite di fasce, fascia già presente): il suo testo vale più di quello generico.
const messaggioDi = causa => causa?.messaggioServer || causa?.message || 'Operazione non riuscita. Riprova.';

/** Riassunto di una fascia per elenco, conferme ed etichette dei pulsanti. */
const riassunto = fascia => `${descriviRicorrenza(fascia)}, ${orario(fascia)}`;

/** Errori evidenti prima dell'invio, con i testi del server: il controllo vero resta suo. */
export function controllaFascia({ ricorrenza, giorni, oraInizio, oraFine, dal, al }) {
    const errori = {};
    if (ricorrenza === 'SETTIMANALE' && giorni.length === 0) errori.giorni = 'Scegli almeno un giorno della settimana';
    if (!oraInizio) errori.oraInizio = "Indica l'orario di inizio";
    if (!oraFine) errori.oraFine = "Indica l'orario di fine";
    else if (oraInizio && oraFine <= oraInizio) errori.oraFine = 'Indica un orario di fine successivo a quello di inizio';
    if (!dal) errori.dal = 'Indica il primo giorno di validità';
    else if (al && al < dal) errori.al = 'Indica un ultimo giorno di validità non precedente al primo';
    return errori;
}

function rigaFascia(fascia, { modifica, rimuovi }) {
    const riga = el('li', null, 'fascia-riga');
    riga.dataset.fascia = fascia.id;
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

/** Agenda in sola lettura: una voce per occorrenza, la modalità solo se non è la stessa per tutte. */
function disegnaAgenda(contenitore, occorrenze) {
    if (occorrenze.length === 0) {
        contenitore.replaceChildren(el('p', 'Nessuna fascia nelle prossime quattro settimane.', 'picus-meta'));
        return;
    }
    const conModalita = !modalitaUnica(occorrenze);
    disegnaOccorrenze(contenitore, occorrenze, occorrenza => {
        const voce = el('span', null, 'fascia-voce');
        voce.append(testoOccorrenza(occorrenza, conModalita));
        return voce;
    }, { limite: OCCORRENZE_VISIBILI });
}

/**
 * Apre nel contenitore le fasce della misura, clonando il modello della pagina. Con fasce già pubblicate il modulo
 * resta chiuso finché l'OPT non ne aggiunge o modifica una. Restituisce la promessa del primo caricamento.
 */
export function collegaFasceOpt(contenitore, modello, { optId, misuraId }) {
    contenitore.replaceChildren(modello.content.cloneNode(true));
    const parte = nome => contenitore.querySelector(`[data-fasce-${nome}]`);
    const form = parte('form');
    const esito = parte('esito');
    const esitoForm = parte('form-esito');
    const titoloForm = parte('form-titolo');
    const salva = parte('salva');
    const annulla = parte('annulla');
    const nuova = parte('nuova');
    const giorni = [...form.querySelectorAll('input[name="giorni"]')];
    const misura = encodeURIComponent(misuraId);
    const opt = encodeURIComponent(optId);
    let fasceCorrenti = [];
    let inModifica = null;
    let aperto = false;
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
        return altri;
    };

    // Il focus va al primo campo da correggere oppure, se l'errore non riguarda un campo, all'esito che lo spiega.
    const segnalaErrore = (testo, opzioni = {}) => {
        mostraEsito(esitoForm, testo, { errore: true, ...opzioni });
        (form.querySelector('[aria-invalid]') ?? esitoForm).focus();
    };

    const segnaInModifica = () => {
        for (const riga of parte('elenco').children) {
            if (inModifica !== null && riga.dataset.fascia === String(inModifica)) riga.setAttribute('aria-current', 'true');
            else riga.removeAttribute('aria-current');
        }
    };

    // Senza fasce il modulo è la sola cosa da fare e resta aperto; con fasce si apre su richiesta.
    const mostraModulo = () => {
        const vuoto = fasceCorrenti.length === 0;
        form.hidden = !aperto && !vuoto;
        nuova.hidden = aperto || vuoto;
        annulla.hidden = !aperto || vuoto;
        segnaInModifica();
    };

    const compila = fascia => {
        const { ricorrenza, oraInizio, oraFine, dal, al } = form.elements;
        ricorrenza.value = fascia.ricorrenza;
        for (const giorno of giorni) giorno.checked = fascia.giorni.includes(giorno.value);
        oraInizio.value = fascia.oraInizio;
        oraFine.value = fascia.oraFine;
        dal.value = fascia.dal;
        al.value = fascia.al ?? '';
    };

    const preparaModulo = fascia => {
        inModifica = fascia?.id ?? null;
        form.reset();
        form.elements.dal.value = oggiARoma();
        if (fascia) compila(fascia);
        titoloForm.textContent = fascia ? `Modifica: ${riassunto(fascia)}` : 'Aggiungi una fascia';
        salva.textContent = fascia ? 'Salva modifiche' : 'Aggiungi fascia';
        pulisciErrori();
        mostraEsito(esitoForm, '');
        aggiornaCadenza();
    };

    const chiudiModulo = () => {
        aperto = false;
        preparaModulo(null);
        mostraModulo();
    };

    const apriModulo = (fascia = null) => {
        aperto = true;
        preparaModulo(fascia);
        mostraModulo();
        titoloForm.focus();
    };

    const disegnaFasce = () => {
        parte('elenco').replaceChildren(...fasceCorrenti.map(fascia => rigaFascia(fascia, { modifica: apriModulo, rimuovi })));
        parte('vuoto').hidden = fasceCorrenti.length > 0;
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
            disegnaAgenda(parte('agenda'), occorrenzeDi(occorrenze));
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
            await carica();
            if (inModifica === fascia.id) chiudiModulo();
            else mostraModulo();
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
    nuova.addEventListener('click', () => apriModulo());
    annulla.addEventListener('click', () => {
        chiudiModulo();
        (nuova.hidden ? titoloForm : nuova).focus();
    });
    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (occupato) return;
        pulisciErrori();
        const dati = corpo();
        const locali = controllaFascia(dati);
        if (Object.keys(locali).length) {
            mostraErrori(locali);
            segnalaErrore('Controlla i campi della fascia');
            return;
        }
        occupato = true;
        salva.disabled = true;
        const modifica = inModifica;
        mostraEsito(esitoForm, modifica ? 'Salvataggio della fascia…' : 'Aggiunta della fascia…');
        try {
            const percorso = `/api/catalogo/offerte-opt/misure/${misura}/fasce` + (modifica ? `/${encodeURIComponent(modifica)}` : '');
            await api(percorso, { method: modifica ? 'PUT' : 'POST', body: dati });
            await carica();
            chiudiModulo();
            mostraEsito(esito, modifica ? 'Fascia aggiornata.' : 'Fascia aggiunta.');
            parte('elenco-titolo').focus();
        } catch (causa) {
            const altri = mostraErrori(causa?.campi);
            segnalaErrore(altri.join(' ') || messaggioDi(causa), { mostraLogin: causa?.stato === 401 });
        } finally {
            occupato = false;
            salva.disabled = false;
        }
    });

    chiudiModulo();
    return carica().then(mostraModulo);
}
