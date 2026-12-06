import { istanteDaOraDiRoma } from './fuso-roma.js';
import { registraErrore } from './registro-errori.js';
import { api } from './area-client.js';
import { leggiRubrica } from './rubrica-banco.js';
import { etichettaDiAttesa } from './attesa-contatto.js';

const ESITI = { IN_ATTESA: 'In attesa di risposta', DISPONIBILE: 'Disponibile', NON_DISPONIBILE: 'Non disponibile' };

/** Pagina della pratica: data dell'appuntamento confermato, biglietto dell'accordo e ultimi erogatori contattati. */
export function avviaPratica(pagina = document.getElementById('contenuto')) {
    mostraDateConfermate();
    collegaBiglietto(document.getElementById('form-accordo'));
    mostraStorico(document.getElementById('storico-recente'), pagina);
}

function parti(data, fuso) {
    const scrivi = opzioni => new Intl.DateTimeFormat('it-IT', { ...opzioni, timeZone: fuso }).format(data);
    return {
        mese: `${scrivi({ weekday: 'short' })}, ${scrivi({ month: 'short' })}`,
        giorno: scrivi({ day: 'numeric' }),
        ora: scrivi({ hour: '2-digit', minute: '2-digit' })
    };
}

function mostraData(blocco, data, fuso) {
    for (const [nome, testo] of Object.entries(parti(data, fuso))) blocco.querySelector(`[data-parte="${nome}"]`).textContent = testo;
}

/* Appuntamento già confermato: la data in evidenza usa l’ora di Roma, come il resto delle pagine. */
function mostraDateConfermate() {
    for (const blocco of document.querySelectorAll('.biglietto-data[data-istante]')) {
        const data = new Date(blocco.dataset.istante);
        if (Number.isNaN(data.getTime())) blocco.hidden = true;
        else mostraData(blocco, data, 'Europe/Rome');
    }
}

/* Accordo: il biglietto si compila mentre si scrive. */
function collegaBiglietto(form) {
    if (!form) return;
    const voce = nome => form.querySelector(`[data-biglietto="${nome}"]`);
    const blocco = voce('data');
    const iniziale = [...blocco.children].map(nodo => nodo.textContent);
    const scrivi = (nodo, testo) => {
        nodo.textContent = testo || 'Da indicare';
        nodo.classList.toggle('segnaposto', !testo);
    };
    const aggiorna = () => {
        const { modalita, dataOra, luogo, nomeReferente, cognomeReferente, telefonoReferente, link } = form.elements;
        const remoto = modalita.value === 'A_DISTANZA';
        const data = istanteDaOraDiRoma(dataOra.value);
        blocco.classList.toggle('segnaposto', !data);
        if (data) mostraData(blocco, data, 'Europe/Rome');
        else [...blocco.children].forEach((nodo, i) => { nodo.textContent = iniziale[i]; });
        voce('luogo-nome').textContent = remoto ? 'Link' : 'Luogo';
        scrivi(voce('luogo'), (remoto ? link : luogo).value.trim());
        voce('referente-riga').hidden = remoto;
        const nome = [nomeReferente.value, cognomeReferente.value].map(testo => testo.trim()).filter(Boolean).join(' ');
        scrivi(voce('referente'), [nome, telefonoReferente.value.trim()].filter(Boolean).join(', '));
    };
    form.addEventListener('input', aggiorna);
    form.addEventListener('change', aggiorna);
    aggiorna();
}

/* Storico: gli erogatori contattati con il loro nome, dal più recente; il contatto in attesa dice da quanto. */
function mostraStorico(storico, pagina) {
    if (!storico || pagina.dataset.stato === 'CREATA') return;
    const id = encodeURIComponent(pagina.dataset.richiestaId);
    Promise.all([
        api(`/api/richieste/${id}/contatti`),
        ...['OPT', 'OPERATORE'].map(ruolo => leggiRubrica(ruolo).catch(() => []))
    ]).then(([contatti, ...rubriche]) => {
        const nomi = new Map(rubriche.flat().map(account => [account.id, account.nomeVisualizzato ?? account.nome]));
        storico.querySelector('ol').replaceChildren(...[...contatti].reverse().slice(0, 4).map(contatto => {
            const riga = document.createElement('li');
            const nome = document.createElement('strong');
            nome.textContent = nomi.get(contatto.erogatoreId) ?? 'Erogatore';
            const esito = document.createElement('span');
            esito.className = 'badge-stato';
            esito.dataset.esito = contatto.esito;
            esito.textContent = etichettaDiAttesa(contatto) || (ESITI[contatto.esito] ?? contatto.esito);
            riga.append(nome, esito);
            return riga;
        }));
        if (!contatti.length) {
            const vuoto = document.createElement('li');
            vuoto.className = 'picus-meta';
            vuoto.textContent = 'Nessun erogatore contattato.';
            storico.querySelector('ol').append(vuoto);
        }
        storico.hidden = false;
    }).catch(causa => {
        // Lo storico completo resta raggiungibile dal link.
        registraErrore('Storico dei contatti non disponibile', causa);
        storico.hidden = false;
    });
}
