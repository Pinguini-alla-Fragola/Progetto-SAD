import { api } from './area-client.js';
import { renderList, listRow } from './list-view.js';
import { confermaOperazione, confermaPresaInCarico } from './conferma.js';
import { aggiornaRifiuto } from './accordo.js';
import { normalizzaChiaveComune } from './mappa-dati.js';
import { urlFotoOpt, caricaPosizioniOpt } from './mappa-sedi.js';
import { caricaNomiComuni, nomeComune } from './avvisi-operativi.js';
import { caricaLista, etichetta, etichette, link, pulsante } from './richieste-area.js';
import { el as elemento, elSvg as forma } from './dom.js';
import { ripiega } from './registro-errori.js';
import { tempoDiAttesa } from './attesa-contatto.js';

/*
 * Coordinamento dal dettaglio della richiesta: presa in carico, contatti con gli erogatori e mappa.
 * La mappa e d3-geo si scaricano solo qui e solo quando la pagina ha la sezione della mappa.
 */
/** Lo stesso segno della mappa: Banco per gli interni, municipio per gli esterni, foto o simbolo per le OPT. */
function segnoErogatore(e, posizione) {
    const tipo = e.tipo === 'INTERNO_BANCO' ? 'banco' : e.tipo === 'ESTERNO_PAGATO_BANCO' ? 'municipio' : 'opt';
    const segno = elemento('span', null, 'erogatore-segno sede-' + tipo);
    segno.setAttribute('aria-hidden', 'true');
    if (tipo === 'opt' && posizione?.fotoVersione != null) {
        const foto = elemento('img');
        foto.src = urlFotoOpt(e.accountId, posizione.fotoVersione);
        foto.alt = '';
        foto.width = 40;
        foto.height = 40;
        foto.loading = 'lazy';
        foto.decoding = 'async';
        segno.classList.add('erogatore-segno-foto');
        segno.append(foto);
        return segno;
    }
    const svg = forma('svg', { viewBox: '-20 -20 40 40', focusable: 'false' });
    if (tipo === 'banco') {
        svg.append(forma('rect', { class: 'sede-fondo', x: -17, y: -17, width: 34, height: 34, rx: 9 }),
            forma('path', { class: 'sede-picus', d: 'M-8.5 9V-8.5h6.5a5 5 0 0 1 0 10h-6.5' }),
            forma('circle', { class: 'sede-picus-punto', cx: 8, cy: 8, r: 2.2 }));
    } else if (tipo === 'municipio') {
        svg.append(forma('rect', { class: 'sede-fondo', x: -16, y: -16, width: 32, height: 32, rx: 8 }),
            forma('path', { class: 'sede-glifo', d: 'M-9-3.5 0-9l9 5.5Zm1.5 3v7m5-7v7m5-7v7m5-7v7M-10 9.5h20' }));
    } else {
        svg.append(forma('circle', { class: 'sede-fondo', r: 17 }),
            forma('path', { class: 'sede-glifo', d: 'M-4.5-2.5a3.5 3.5 0 1 0 0-.01M-11 9v-1.5a5.5 5.5 0 0 1 5.5-5.5h2a5.5 5.5 0 0 1 5.5 5.5V9m2.5-17a3.5 3.5 0 0 1 0 7m2.5 3a5.5 5.5 0 0 1 3 5V9' }));
    }
    segno.append(svg);
    return segno;
}

/** Ritiro del contatto in attesa: l’erogatore riceve un avviso e non è più tra i candidati della richiesta. */
function pulsanteRitiro(id, attesa, erogatore, esito) {
    const nodo = pulsante('Ritira contatto', async () => {
        await api('/api/richieste/' + id + '/contatti/' + encodeURIComponent(attesa.id) + '/ritiro', { method: 'POST' });
        location.reload();
    }, esito, () => confermaOperazione({
        titolo: 'Ritirare il contatto?', richiesta: erogatore || 'Erogatore interpellato',
        testo: 'L’erogatore riceve un avviso e non potrà più rispondere. Non comparirà più tra i candidati di questa richiesta.',
        azione: 'Ritira contatto', pericolo: true
    }));
    nodo.className = 'btn btn-secondary btn-sm';
    return nodo;
}

const chiaveContatto = e => e.accountId + '|' + e.ambito;
const descriviCarico = c => c.caricoAppuntamenti === 1 ? '1 appuntamento confermato'
    : c.caricoAppuntamenti ? c.caricoAppuntamenti + ' appuntamenti confermati' : 'Nessun appuntamento confermato';
const OPZIONI_LISTA_CANDIDATI = Object.freeze({
    empty: 'Nessun erogatore compatibile al momento.',
    searchLabel: 'Cerca nell’elenco',
    filters: [{ key: 'ambito', label: 'Area di erogazione', labels: etichette }]
});

/** «In attesa della risposta di …», con da quanto tempo il contatto aspetta. */
function fraseAttesa(attesa, erogatore) {
    const tempo = tempoDiAttesa(attesa);
    const chi = erogatore ? 'di ' + erogatore : 'dell’erogatore';
    return 'In attesa della risposta ' + chi + (tempo ? ' da ' + tempo : '') + '.';
}

/** Avanzamento verso il rifiuto e frase che dice cosa fare ora. */
function mostraStatoContatti({ id, esito, candidati, ultimi, attesa, azioniRitiro }) {
    const avanzamento = document.getElementById('rifiuto-avanzamento');
    if (avanzamento) {
        avanzamento.max = Math.max(1, candidati.length);
        avanzamento.value = candidati.filter(({ erogatore: e }) => ultimi.get(chiaveContatto(e))?.esito === 'NON_DISPONIBILE').length;
    }
    if (attesa) {
        const erogatore = candidati.find(({ erogatore: e }) => e.accountId === attesa.erogatoreId
            && e.ambito === attesa.ambito)?.erogatore.nomeVisualizzato;
        esito.textContent = fraseAttesa(attesa, erogatore);
        azioniRitiro?.append(pulsanteRitiro(id, attesa, erogatore, esito));
    } else {
        esito.textContent = candidati.some(({ erogatore: e }) => ultimi.get(chiaveContatto(e))?.esito === 'DISPONIBILE')
            ? 'C’è un erogatore disponibile: assegnagli la richiesta.'
            : candidati.length ? 'Scegli un erogatore e chiedigli la disponibilità.' : 'Nessun erogatore compatibile al momento.';
    }
    const titoloCandidati = document.getElementById('titolo-candidati');
    if (titoloCandidati) titoloCandidati.hidden = false;
}

/**
 * Le stesse azioni nell'elenco e nel pannello della mappa; l'esito compare dove si è premuto. Con una risposta in
 * attesa non si chiede a nessun altro; il Centro PICUS a distanza si sblocca dopo aver sentito gli erogatori locali.
 */
function azioniCandidato(contesto, c, esitoAzione = contesto.esito) {
    const { id, ultimi, attesa, localiDaValutare } = contesto;
    const e = c.erogatore;
    const ultimo = ultimi.get(chiaveContatto(e));
    const bottoni = [];
    if (!attesa) {
        bottoni.push(ultimo?.esito === 'DISPONIBILE' ? pulsante('Assegna richiesta', async () => {
            await api('/api/contatti-disponibilita/' + ultimo.id + '/assegnazione', { method: 'POST' });
            location.reload();
        }, esitoAzione) : pulsante(ultimo ? 'Chiedi di nuovo' : 'Chiedi disponibilità', async () => {
            await api('/api/richieste/' + id + '/contatti', {
                method: 'POST', body: { erogatoreId: e.accountId, ambito: e.ambito }
            });
            location.reload();
        }, esitoAzione));
        if (ultimo?.esito === 'NON_DISPONIBILE') bottoni[0].className = 'btn btn-secondary btn-sm';
    }
    if (e.ambito === 'CENTRO_PICUS_A_DISTANZA' && localiDaValutare) bottoni.forEach(button => { button.disabled = true; });
    return bottoni;
}

/** Riga di un erogatore candidato; passandoci sopra si indica il suo comune sulla mappa. */
function rigaCandidato(contesto, c, posizioni) {
    const { ultimi, comuni, localiDaValutare } = contesto;
    const e = c.erogatore;
    const ultimo = ultimi.get(chiaveContatto(e));
    const remoto = e.ambito === 'CENTRO_PICUS_A_DISTANZA';
    const nodo = elemento('article', null, 'picus-list-row erogatore');
    nodo.dataset.ambito = e.ambito;
    if (ultimo) nodo.dataset.esito = ultimo.esito;
    nodo.dataset.comuneChiave = remoto ? '__remoto__' : normalizzaChiaveComune(e.comuneCodice);
    const testo = elemento('div', null, 'erogatore-testo');
    testo.append(elemento('strong', e.nomeVisualizzato),
        elemento('p', remoto ? 'Centro PICUS, a distanza' : nomeComune(e.comuneCodice, comuni) + ' · ' + etichetta(e.ambito), 'erogatore-luogo'),
        elemento('p', [etichetta(e.tipo), descriviCarico(c)].join(' · '), 'picus-meta'));
    if (ultimo) {
        const stato = elemento('span', etichetta(ultimo.esito), 'badge-stato');
        stato.dataset.esito = ultimo.esito;
        testo.append(stato);
    }
    if (remoto && localiDaValutare) testo.append(elemento('p', 'Si sblocca dopo aver sentito gli erogatori locali.', 'erogatore-nota'));
    const controlli = elemento('div', null, 'picus-actions');
    controlli.append(...azioniCandidato(contesto, c));
    nodo.append(segnoErogatore(e, posizioni.get(e.accountId)), testo, controlli);
    if (!remoto) {
        nodo.addEventListener?.('pointerenter', () => contesto.mappa?.evidenziaComune?.(nodo.dataset.comuneChiave));
        nodo.addEventListener?.('pointerleave', () => contesto.mappa?.evidenziaComune?.(null));
    }
    return listRow(nodo, { filters: { ambito: e.ambito } });
}

/** La mappa filtra l'elenco sul comune scelto; se non si carica, l'elenco resta com'è. */
function avviaMappa(contesto, sezione, posizioniOpt) {
    const { candidati, contatti, righe } = contesto;
    const boxCandidati = document.getElementById('candidati');
    return import('./mappa-erogatori.js').then(({ avviaMappaErogatori }) => avviaMappaErogatori({
        sezione,
        candidati,
        contatti,
        posizioniOptPronte: posizioniOpt,
        descriviCandidato: ({ candidato: c, ultimo }) => ({
            meta: [c.erogatore.ambito === 'CENTRO_PICUS_A_DISTANZA' ? 'A distanza' : etichetta(c.erogatore.ambito),
                descriviCarico(c)].join(' · '),
            esito: ultimo?.esito,
            testoEsito: ultimo ? etichetta(ultimo.esito) : ''
        }),
        azioniCandidato: ({ candidato: c }) => {
            const esitoPannello = elemento('p', null, 'mappa-pannello-esito');
            esitoPannello.setAttribute('role', 'status');
            return [...azioniCandidato(contesto, c, esitoPannello), esitoPannello];
        },
        onSelezionaComune: chiave => {
            if (!boxCandidati) return;
            renderList(boxCandidati, chiave ? righe.filter(r => r.dataset.comuneChiave === chiave) : righe, {
                ...OPZIONI_LISTA_CANDIDATI,
                empty: chiave ? 'Nessun erogatore in questo comune.' : OPZIONI_LISTA_CANDIDATI.empty
            });
        }
    })).catch(ripiega('Mappa degli erogatori non disponibile', () => null));
}

/**
 * Contatti già fatti, erogatori candidati e, se la pagina la prevede, la mappa. Il ritiro del contatto in attesa va
 * in azioniRitiro, se l'account può ritirarlo.
 */
async function mostraContatti(id, esito, azioniRitiro = null) {
    const [contatti, candidati, comuni] = await Promise.all([
        api('/api/richieste/' + id + '/contatti'),
        api('/api/richieste/' + id + '/candidati'),
        caricaNomiComuni()
    ]);
    aggiornaRifiuto(contatti, candidati);
    const ultimi = new Map(contatti.map(c => [c.erogatoreId + '|' + c.ambito, c]));
    const attesa = contatti.find(c => c.esito === 'IN_ATTESA');
    const contesto = {
        id, esito, contatti, candidati, comuni, ultimi, attesa, azioniRitiro, righe: [], mappa: null,
        localiDaValutare: candidati.some(({ erogatore: e }) => e.ambito !== 'CENTRO_PICUS_A_DISTANZA'
            && ultimi.get(chiaveContatto(e))?.esito !== 'NON_DISPONIBILE')
    };
    mostraStatoContatti(contesto);
    // Le sedi delle OPT servono sia alle foto dell'elenco sia alla mappa: si leggono una volta sola.
    const idsOpt = candidati.map(c => c.erogatore).filter(e => e.tipo === 'OPT').map(e => e.accountId);
    const posizioniOpt = caricaPosizioniOpt(idsOpt, url => api(url));
    const { posizioni } = await posizioniOpt;
    await caricaLista('candidati', async () => {
        const costruite = candidati.map(c => rigaCandidato(contesto, c, posizioni));
        contesto.righe.push(...costruite);
        return costruite;
    }, OPZIONI_LISTA_CANDIDATI.empty, ['ambito']);
    const mappaSezione = document.getElementById('sezione-mappa-erogatori');
    if (mappaSezione) contesto.mappa = await avviaMappa(contesto, mappaSezione, posizioniOpt);
}

export async function avviaCoordinamento(pagina) {
    // Comandi ammessi dallo stato e consentiti all'account, calcolati dal server.
    const ammesse = new Set((pagina.dataset.azioni || '').split(' ').filter(Boolean));
    const id = encodeURIComponent(pagina.dataset.richiestaId);
    const azioni = document.getElementById('coordinamento-azioni');
    const esito = document.getElementById('coordinamento-esito');
    if (ammesse.has('PRENDI_IN_CARICO')) {
        azioni.append(pulsante('Prendi in carico', async () => {
            await api('/api/richieste/' + id + '/presa-in-carico', { method: 'POST' });
            location.reload();
        }, esito, () => confermaPresaInCarico(pagina.dataset.misura, pagina.dataset.opt)));
        return;
    }
    if (ammesse.has('CONFERMA')) {
        esito.textContent = 'Concorda l’appuntamento con le parti, poi registra l’accordo.';
        return;
    }
    if (!ammesse.has('INTERPELLA')) return;
    esito.textContent = 'Caricamento dei contatti…';
    try {
        await mostraContatti(id, esito, ammesse.has('RITIRA_CONTATTO') ? azioni : null);
        const aggiorna = link('Aggiorna', location.pathname + location.search);
        aggiorna.className = 'btn btn-ghost btn-sm';
        azioni.append(aggiorna);
    } catch (causa) {
        esito.textContent = causa.stato ? causa.message : 'Connessione interrotta. Ricarica per aggiornare i contatti.';
        esito.classList.add('picus-errore');
        azioni.append(link('Riprova', location.pathname + location.search));
    }
}
