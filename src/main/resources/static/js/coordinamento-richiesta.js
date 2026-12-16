import { api } from './area-client.js';
import { renderList, listRow, riordinaLista } from './list-view.js';
import { confermaOperazione, confermaPresaInCarico } from './conferma.js';
import { aggiornaRifiuto, motivoBloccoRifiuto } from './accordo.js';
import { chiaveContatto, ultimiContatti } from './contatti-erogatori.js';
import { chiaviComuniErogatore, normalizzaChiaveComune } from './mappa-dati.js';
import { urlFotoOpt } from './foto-opt.js';
import { caricaPosizioniOpt } from './mappa-sedi.js';
import { caricaNomiComuni, nomeComune } from './avvisi-operativi.js';
import { caricaLista, etichetta, etichette, link, pulsante } from './richieste-area.js';
import { el as elemento, elSvg as forma, mantieniComandoVisibile } from './dom.js';
import { registraErrore, ripiega } from './registro-errori.js';
import { tempoDiAttesa, etichettaDiAttesa } from './attesa-contatto.js';
import { icona } from './pannello-contenuti.js';
import { messaggioErrore, mostraAttesa, mostraEsito } from './esiti-form.js';
import { guidaCarico, mostraCarico, quadroCarichi, seguiCarichi } from './carico-erogatori.js';

/*
 * Coordinamento dal dettaglio della richiesta: presa in carico, contatti con gli erogatori e mappa.
 * La mappa e d3-geo si scaricano solo qui e solo quando la pagina ha la sezione della mappa. Prima della presa in
 * carico mappa ed elenco sono in sola lettura: si vede chi c'è, senza azioni.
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

/** Azione della riga dell'erogatore: un pulsante a pillola con l'icona, dentro l'elenco e nel pannello della mappa. */
function pillola(testo, nomeIcona, tono, azione, esito, conferma) {
    const nodo = pulsante(testo, azione, esito, conferma);
    nodo.className = 'btn btn-azione btn-' + tono;
    nodo.prepend(icona(nomeIcona));
    return nodo;
}

/** Ritiro del contatto in attesa: l’erogatore riceve un avviso e non è più tra i candidati della richiesta. */
function pulsanteRitiro(id, attesa, erogatore, esito) {
    return pillola('Ritira', 'undo', 'secondary', async () => {
        await api('/api/richieste/' + id + '/contatti/' + encodeURIComponent(attesa.id) + '/ritiro', { method: 'POST' });
        location.reload();
    }, esito, () => confermaOperazione({
        titolo: 'Ritirare la richiesta di disponibilità?',
        testo: (erogatore || 'L’erogatore') + ' non potrà più rispondere.', azione: 'Ritira'
    }));
}

const PUNTI = Object.freeze({
    IN_ATTESA: 'in_attesa', DISPONIBILE: 'disponibile', NON_DISPONIBILE: 'non_disponibile', RITIRATO: 'ritirato'
});
const ESITI_RIGA = Object.freeze({
    IN_ATTESA: 'In attesa di risposta', DISPONIBILE: 'Disponibile', NON_DISPONIBILE: 'Non disponibile',
    RITIRATO: 'Richiesta ritirata'
});

/** Esito dell'ultimo contatto con il pallino del suo colore; per l'attesa dice da quanto. */
function esitoRiga(ultimo) {
    const nodo = elemento('span', null, 'esito-erogatore');
    const punto = elemento('span', null, 'punto punto-' + (PUNTI[ultimo.esito] ?? 'ritirato'));
    punto.setAttribute('aria-hidden', 'true');
    nodo.append(punto, elemento('span', etichettaDiAttesa(ultimo) || ESITI_RIGA[ultimo.esito] || etichetta(ultimo.esito)));
    return nodo;
}

/** «Casoria · comune limitrofo», «Operatore del Banco · a distanza»: dove e come lavora l'erogatore. */
function luogoErogatore(e, comuni) {
    const dove = e.ambito === 'CENTRO_PICUS_A_DISTANZA' ? 'a distanza'
        : nomeComune(e.comuneCodice, comuni) + ' · ' + etichetta(e.ambito).toLowerCase();
    return e.tipo === 'OPT' ? dove : etichetta(e.tipo) + ' · ' + dove;
}

const ELENCO_COMUNI = new Intl.ListFormat('it', { type: 'conjunction' });

/** Nomi degli altri comuni vicini alla richiesta in cui lavora l'operatore, escluso quello indicato. */
function nomiAltriComuni(e, comuni, escluso) {
    const chiaveEsclusa = normalizzaChiaveComune(escluso);
    return chiaviComuniErogatore(e).filter(chiave => chiave !== chiaveEsclusa).map(chiave => nomeComune(chiave, comuni));
}

/** «Lavora anche a Gragnano e Lettere», oppure vuoto se l'operatore lavora solo nel comune indicato. */
export function altriComuniErogatore(e, comuni, escluso = e.comuneCodice) {
    const altri = nomiAltriComuni(e, comuni, escluso);
    return altri.length ? 'Lavora anche a ' + ELENCO_COMUNI.format(altri) : '';
}

/**
 * Riga del pannello di un comune sulla mappa: sul comune che rende compatibile l'operatore dice l'ambito e dove altro
 * lavora, su un altro suo comune solo dove altro lavora.
 */
export function metaVoceMappa(e, comuneVoce, comuni) {
    if (e.ambito === 'CENTRO_PICUS_A_DISTANZA') return 'A distanza';
    const principale = !comuneVoce || normalizzaChiaveComune(comuneVoce) === normalizzaChiaveComune(e.comuneCodice);
    if (!principale) return altriComuniErogatore(e, comuni, comuneVoce);
    const altri = nomiAltriComuni(e, comuni, e.comuneCodice);
    return [etichetta(e.ambito), altri.length ? 'lavora anche a ' + ELENCO_COMUNI.format(altri) : '']
        .filter(Boolean).join(' · ');
}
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

/** {@return la frase del prossimo passo: chi aspetta una risposta, chi è disponibile o a chi chiedere} */
function fraseProssimoPasso({ candidati, ultimi, attesa }) {
    if (attesa) {
        const erogatore = candidati.find(({ erogatore: e }) => e.accountId === attesa.erogatoreId
            && e.ambito === attesa.ambito)?.erogatore.nomeVisualizzato;
        return fraseAttesa(attesa, erogatore);
    }
    if (candidati.some(({ erogatore: e }) => ultimi.get(chiaveContatto(e))?.esito === 'DISPONIBILE')) {
        return 'C’è un erogatore disponibile: assegnagli la richiesta.';
    }
    return candidati.length ? 'Scegli un erogatore e chiedigli la disponibilità.' : 'Nessun erogatore compatibile al momento.';
}

/** Chiude l'attesa dei contatti con il prossimo passo, in testo semplice: non è né una conferma né un errore. */
function mostraStatoContatti(contesto) {
    mostraEsito(contesto.esito, fraseProssimoPasso(contesto), { neutro: true });
    const titoloCandidati = document.getElementById('titolo-candidati');
    if (titoloCandidati) titoloCandidati.hidden = false;
}

/**
 * Le stesse azioni nell'elenco e nel pannello della mappa; l'esito compare dove si è premuto. Con una risposta in
 * attesa non si chiede a nessun altro e si può solo ritirare quel contatto; il Centro PICUS a distanza si sblocca dopo
 * aver sentito gli erogatori locali. In sola lettura, prima della presa in carico, non ci sono azioni.
 */
function azioniCandidato(contesto, c, esitoAzione = contesto.esito) {
    const { id, ultimi, attesa, bloccoDistanza, solaLettura, ritiro } = contesto;
    if (solaLettura) return [];
    const e = c.erogatore;
    const ultimo = ultimi.get(chiaveContatto(e));
    if (attesa) {
        return ritiro && ultimo?.id === attesa.id ? [pulsanteRitiro(id, attesa, e.nomeVisualizzato, esitoAzione)] : [];
    }
    const chiedi = async () => {
        await api('/api/richieste/' + id + '/contatti', {
            method: 'POST', body: { erogatoreId: e.accountId, ambito: e.ambito }
        });
        location.reload();
    };
    let bottone;
    if (ultimo?.esito === 'DISPONIBILE') {
        bottone = pillola('Assegna', 'check', 'primary', async () => {
            await api('/api/contatti-disponibilita/' + ultimo.id + '/assegnazione', { method: 'POST' });
            location.reload();
        }, esitoAzione);
    } else {
        bottone = ultimo ? pillola('Chiedi di nuovo', 'refresh', 'secondary', chiedi, esitoAzione)
            : pillola('Chiedi', 'send', 'primary', chiedi, esitoAzione);
    }
    if (e.ambito === 'CENTRO_PICUS_A_DISTANZA' && bloccoDistanza) bottone.disabled = true;
    return [bottone];
}

/** Riga di un erogatore candidato; passandoci sopra si indica il suo comune sulla mappa. */
function rigaCandidato(contesto, c, posizioni) {
    const { ultimi, comuni, bloccoDistanza, solaLettura } = contesto;
    const e = c.erogatore;
    const ultimo = ultimi.get(chiaveContatto(e));
    const remoto = e.ambito === 'CENTRO_PICUS_A_DISTANZA';
    const nodo = elemento('article', null, 'picus-list-row erogatore');
    nodo.dataset.ambito = e.ambito;
    if (ultimo) nodo.dataset.esito = ultimo.esito;
    nodo.dataset.comuneChiave = remoto ? '__remoto__' : normalizzaChiaveComune(e.comuneCodice);
    // La mappa filtra l'elenco su ogni comune in cui l'operatore lavora, non solo su quello principale.
    nodo.dataset.comuniChiavi = remoto ? '__remoto__' : chiaviComuniErogatore(e).join(' ');
    const testo = elemento('div', null, 'erogatore-testo');
    testo.append(elemento('strong', e.nomeVisualizzato), elemento('p', luogoErogatore(e, comuni), 'erogatore-luogo'));
    const altrove = remoto ? '' : altriComuniErogatore(e, comuni);
    if (altrove) testo.append(elemento('p', altrove, 'erogatore-luogo erogatore-altri-comuni'));
    if (remoto && bloccoDistanza && !solaLettura) {
        testo.append(elemento('p', bloccoDistanza, 'erogatore-nota'));
    }
    nodo.append(segnoErogatore(e, posizioni.get(e.accountId)), testo);
    const azioni = azioniCandidato(contesto, c);
    if (ultimo || azioni.length) {
        const piede = elemento('div', null, 'erogatore-piede');
        if (ultimo) piede.append(esitoRiga(ultimo));
        piede.append(...azioni);
        nodo.append(piede);
    }
    if (!remoto) {
        nodo.addEventListener?.('pointerenter', () => contesto.mappa?.evidenziaComune?.(nodo.dataset.comuneChiave));
        nodo.addEventListener?.('pointerleave', () => contesto.mappa?.evidenziaComune?.(null));
    }
    const ricerca = nodo.textContent;
    const carico = elemento('p', null, 'erogatore-carico');
    mostraCarico(carico, c, contesto.quadro);
    testo.append(carico);
    return listRow(nodo, { text: ricerca, filters: { ambito: e.ambito }, data: c });
}

/** L'ordine del server vale anche dopo aver tolto il filtro per comune. I comandi conservano il destinatario. */
function aggiornaCarichi(contesto, dati) {
    if (dati) contesto.quadro = quadroCarichi(dati);
    else contesto.quadro.aggiornato = false;
    const { quadro, righe, guida, mappa } = contesto;
    const lista = document.getElementById('candidati');
    mantieniComandoVisibile(lista, righe, () => {
        guida.aggiorna(quadro);
        for (const riga of righe) mostraCarico(riga.querySelector('.erogatore-carico'), riga.listData, quadro);
        if (!quadro.aggiornato) return;
        const confronta = (a, b) => quadro.posizione(a.listData) - quadro.posizione(b.listData);
        righe.sort(confronta);
        riordinaLista(lista, confronta);
    });
    mappa?.aggiornaCarichi();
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
        carichi: () => contesto.quadro,
        riprova: contesto.riprova,
        descriviCandidato: ({ candidato: c, ultimo, comuneVoce }) => ({
            meta: metaVoceMappa(c.erogatore, comuneVoce, contesto.comuni),
            esito: ultimo?.esito,
            testoEsito: ultimo ? etichettaDiAttesa(ultimo) || ESITI_RIGA[ultimo.esito] || etichetta(ultimo.esito) : ''
        }),
        azioniCandidato: ({ candidato: c }) => {
            const esitoPannello = elemento('p', null, 'mappa-pannello-esito');
            esitoPannello.setAttribute('role', 'status');
            return [...azioniCandidato(contesto, c, esitoPannello), esitoPannello];
        },
        onSelezionaComune: chiave => {
            if (!boxCandidati) return;
            renderList(boxCandidati, chiave ? righe.filter(r => r.dataset.comuniChiavi.split(' ').includes(chiave)) : righe, {
                ...OPZIONI_LISTA_CANDIDATI,
                empty: chiave ? 'Nessun erogatore in questo comune.' : OPZIONI_LISTA_CANDIDATI.empty
            });
        }
    })).catch(ripiega('Mappa degli erogatori non disponibile', () => null));
}

/**
 * Contatti già fatti, erogatori candidati e, se la pagina la prevede, la mappa. Con `ritiro` le righe offrono il ritiro
 * del contatto in attesa; con `solaLettura` l'elenco mostra solo chi c'è e la frase del passo non cambia.
 */
async function mostraContatti(pagina, id, esito, { ritiro = false, solaLettura = false } = {}) {
    const percorso = '/api/richieste/' + id + '/candidati';
    const leggiCandidati = automatica => api(percorso, { automatica, timeout: 15_000 });
    const seguiti = seguiCarichi(pagina, () => leggiCandidati(true));
    const [contatti, candidati, comuni, comandi] = await Promise.all([
        api('/api/richieste/' + id + '/contatti'),
        leggiCandidati(false),
        caricaNomiComuni(),
        solaLettura ? null : api('/api/richieste/' + id + '/azioni')
    ]);
    const ultimi = ultimiContatti(contatti);
    const attesa = contatti.find(c => c.esito === 'IN_ATTESA');
    // Blocchi decisi dal server con le regole dei comandi: il browser li mostra soltanto.
    const bloccoDistanza = comandi?.bloccoInterpelloADistanza ?? '';
    const contesto = {
        id, esito, contatti, candidati, comuni, ultimi, attesa, ritiro, solaLettura, righe: [], mappa: null,
        bloccoDistanza, quadro: quadroCarichi(candidati), riprova: seguiti.riprova,
        guida: guidaCarico(seguiti.riprova)
    };
    document.getElementById('guida-carico')?.append(contesto.guida.box);
    contesto.guida.aggiorna(contesto.quadro);
    if (!solaLettura) {
        aggiornaRifiuto(motivoBloccoRifiuto(comandi));
        mostraStatoContatti(contesto);
    }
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
    void seguiti.avvia(candidati, dati => aggiornaCarichi(contesto, dati));
    if (mappaSezione) {
        // L'elenco si vede anche se la mappa non si scarica.
        mappaSezione.hidden = false;
        contesto.mappa = await avviaMappa(contesto, mappaSezione, posizioniOpt);
    }
}

export async function avviaCoordinamento(pagina) {
    // Comandi ammessi dallo stato e consentiti all'account, calcolati dal server.
    const ammesse = new Set((pagina.dataset.azioni || '').split(' ').filter(Boolean));
    const id = encodeURIComponent(pagina.dataset.richiestaId);
    const azioni = document.getElementById('coordinamento-azioni');
    const esito = document.getElementById('coordinamento-esito');
    const solaLettura = ammesse.has('PRENDI_IN_CARICO');
    if (solaLettura) {
        azioni.append(pulsante('Prendi in carico', async () => {
            await api('/api/richieste/' + id + '/presa-in-carico', { method: 'POST' });
            location.reload();
        }, esito, () => confermaPresaInCarico(pagina.dataset.opt)));
        if (!document.getElementById('sezione-mappa-erogatori')) return;
    } else {
        if (!ammesse.has('INTERPELLA')) return;
        mostraAttesa(esito, 'Caricamento dei contatti');
    }
    try {
        await mostraContatti(pagina, id, esito, { solaLettura, ritiro: ammesse.has('RITIRA_CONTATTO') });
    } catch (causa) {
        registraErrore('Contatti non caricati', causa);
        mostraEsito(esito, messaggioErrore(causa, { rete: 'Ricarica per aggiornare i contatti.' }), { errore: true });
        azioni.append(link('Riprova', location.pathname + location.search));
    }
}
