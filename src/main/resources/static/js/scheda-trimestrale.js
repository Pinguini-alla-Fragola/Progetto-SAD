import { iscrivi } from './aggiornamenti.js';
import { api, ErroreHttp } from './area-client.js';
import { confermaOperazione } from './conferma.js';
import { el } from './dom.js';
import { ElencoPaginato } from './elenco-paginato.js';
import { messaggioErrore, mostraAttesa, mostraErroriForm, mostraEsito, pulisciErroriForm } from './esiti-form.js';
import { ascolta, EVENTI } from './eventi-area.js';
import { formattaDataOra, ilGiorno } from './formato-data.js';
import { linkScarica } from './monitoraggio-dom.js';
import { descriviDisponibilita } from './rettifiche-disponibilita.js';
import {
    CONTRATTI, GRUPPI, LIVELLI, campoDelModulo, formattaData, formattaEuro, formattaNumero, leggiDecimale, leggiIntero,
    mesiTrimestre, nomeTrimestre, nomeVoce, periodiApribili, quadrature, scriviDecimale, verificaEta
} from './scheda-voci.js';
import { VociFigure } from './voci-figure.js';

const SCHEDE = '/api/monitoraggio/schede';

const TESTI = Object.freeze({
    OPERATORE: {
        titolo: 'Scheda del', invia: 'Invia la scheda', oggetto: 'la scheda inviata',
        chiusa: 'Il Banco non ha aperto le rettifiche: la scheda inviata resta com’è.',
        nota: 'Dopo l’invio puoi correggerla solo quando il Banco apre le rettifiche.',
        inviata: 'Scheda inviata.', ricevuta: 'La tua scheda è stata ricevuta', nomi: ['scheda', 'schede'],
        vuoto: 'Non hai ancora inviato schede: dopo il primo invio le trovi qui.'
    },
    OPT: {
        titolo: 'Conteggi del', invia: 'Invia i conteggi', oggetto: 'i conteggi inviati',
        chiusa: 'Il Banco non ha aperto le rettifiche: i conteggi inviati restano come sono.',
        nota: 'Dopo l’invio puoi correggerli solo quando il Banco apre le rettifiche.',
        inviata: 'Conteggi inviati.', ricevuta: 'I tuoi conteggi sono stati ricevuti', nomi: ['invio', 'invii'],
        vuoto: 'Non hai ancora inviato conteggi: dopo il primo invio li trovi qui.'
    }
});
const INQUADRAMENTO = ['luogoNascita', 'dataNascita', 'contratto', 'livello', 'costoOrario'];
const ERRORE_INTERO = 'Usa un numero intero, anche 0.';
const ERRORE_DECIMALE = 'Usa un numero, per esempio 126,5.';
const DATO_MANCANTE = 'Manca: chiedi al Banco di aggiungerlo al tuo profilo.';
const ANAGRAFICA_NON_DISPONIBILE = 'Dati anagrafici non disponibili in questo momento';

function opzione(testo, valore) {
    const nodo = el('option', testo);
    nodo.value = valore;
    return nodo;
}

function campoNumero(etichetta, nome) {
    const campo = el('label', etichetta, 'campo');
    const input = el('input', null, 'form-control');
    Object.assign(input, { name: nome, type: 'text', inputMode: 'numeric', autocomplete: 'off', maxLength: 9 });
    campo.append(input);
    return campo;
}

function griglia({ gruppo, voci }) {
    const box = el('div', null, 'numeri');
    box.append(...voci.map(({ campo, etichetta }) => campoNumero(etichetta, nomeVoce(gruppo, campo))));
    return box;
}

function sezione(legenda, ...contenuto) {
    const box = el('fieldset', null, 'mon-sezione');
    box.append(el('legend', legenda), ...contenuto);
    return box;
}

/**
 * Le voci dell'attività, come nel modello: nuclei, destinatari con le fasce d'età e la loro verifica, «di cui».
 *
 * @returns {{somma: HTMLElement, verifica: HTMLElement, nota: HTMLElement, fasce: HTMLElement}} i testi che cambiano
 */
function costruisciAttivita(contenitore) {
    const [nuclei, destinatari, eta, diCui] = GRUPPI;
    const somma = el('strong', '—');
    const totale = el('p', null, 'somma');
    totale.append(el('span', 'Destinatari finali'), somma);
    const fasce = griglia(eta);
    fasce.setAttribute('role', 'group');
    fasce.setAttribute('aria-label', 'Età dei destinatari finali');
    const verifica = el('p', null, 'verifica');
    verifica.setAttribute('aria-live', 'polite');
    const nota = el('p', 'Ogni numero non può superare i destinatari finali.', 'picus-meta');
    contenitore.replaceChildren(
        sezione(nuclei.titolo, griglia(nuclei)),
        sezione(destinatari.titolo, griglia(destinatari), totale, fasce, verifica),
        sezione(diCui.titolo, nota, griglia(diCui)));
    return { somma, verifica, nota, fasce };
}

/**
 * Opzioni di un invio che tengono la scheda registrata mandata dal server con un conflitto (409): la scheda del
 * trimestre già ricevuta, o quella in vigore per una rettifica. L'errore della chiamata porta solo testo e campi, per
 * questo la scheda si prende mentre si legge la risposta.
 *
 * @returns {{opzioni: object, registrata: () => object|null}}
 */
function conSchedaRegistrata(opzioni) {
    let registrata = null;
    const decodificaJson = testo => {
        const dati = JSON.parse(testo);
        registrata = dati?.schedaRegistrata ?? null;
        return dati;
    };
    return { opzioni: { ...opzioni, decodificaJson }, registrata: () => registrata };
}

/** Il modulo della scheda di un trimestre: lettura, compilazione, invio e rettifica. */
class ModuloScheda {

    constructor(form, tipo) {
        this.form = form;
        this.tipo = tipo;
        this.testi = TESTI[tipo];
        this.modulo = null;
        this.rettifica = false;
        this.modificaInquadramento = false;
        this.modificato = false;
        this.inCorso = false;
        this.progressivo = 0;
        this.dopoInvio = () => {};
        const nodo = nome => form.querySelector(`[data-${nome}]`);
        this.nodi = {
            titolo: nodo('scheda-titolo'), mesi: nodo('scheda-mesi'), stato: nodo('scheda-stato'),
            esito: nodo('scheda-esito'), campi: nodo('scheda-campi'), inviata: nodo('scheda-inviata'),
            quando: nodo('inviata-quando'), testoRettifica: nodo('inviata-rettifica'), rettifica: nodo('rettifica'),
            scarica: nodo('scarica'), nota: nodo('invio-nota'), invia: nodo('invia'),
            annulla: nodo('annulla-rettifica'), datiFissi: nodo('dati-fissi'), inquadramento: nodo('inquadramento'),
            modifica: nodo('modifica-inquadramento'), invio: form.querySelector('.invio'),
            periodo: nodo('periodo'), anno: nodo('periodo-anno')
        };
        this.nodi.trimestri = [...this.nodi.periodo.querySelectorAll('[data-trimestre]')];
        this.periodi = null;
        this.verifiche = costruisciAttivita(nodo('attivita'));
        const figure = nodo('figure');
        this.voci = tipo === 'OPERATORE' && figure ? new VociFigure(figure, { cambiate: () => {
            this.modificato = true;
            this.aggiornaVerifiche();
        } }) : null;
        this.costruisciScelte();
        this.collega();
    }

    /**
     * Anno e trimestre: si apre l'ultimo trimestre concluso, il solo da compilare, e quelli già inviati, segnati da ✓;
     * gli altri restano spenti. Ultimo concluso e trimestri inviati li dà il server con il modulo.
     */
    mostraPeriodo(trimestre) {
        const { nodi, periodi } = this;
        if (!periodi) return;
        const anni = periodi.anni.map(String);
        if ([...nodi.anno.options].map(({ value }) => value).join() !== anni.join()) {
            nodi.anno.replaceChildren(...anni.map(anno => opzione(anno, anno)));
        }
        nodi.anno.value = String(trimestre.anno);
        for (const pulsante of nodi.trimestri) {
            const corrente = { anno: trimestre.anno, numero: Number(pulsante.dataset.trimestre) };
            const inviato = periodi.inviato(corrente);
            pulsante.disabled = this.inCorso || !periodi.apribile(corrente);
            pulsante.setAttribute('aria-pressed', String(corrente.numero === trimestre.numero));
            pulsante.toggleAttribute('data-inviato', inviato);
            pulsante.querySelector('.sr-only')?.remove();
            if (inviato) pulsante.append(Object.assign(el('span'), { className: 'sr-only', textContent: ', inviato' }));
        }
        nodi.anno.disabled = this.inCorso || anni.length < 2;
        nodi.anno.dispatchEvent(new Event('selettore:aggiorna'));
    }

    /** Le scelte dell'inquadramento dell'operatore. */
    costruisciScelte() {
        if (this.tipo !== 'OPERATORE') return;
        const scelte = (nome, voci, vuota) => this.form.elements.namedItem(nome)
            .replaceChildren(opzione(vuota, ''), ...voci.map(([valore, testo]) => opzione(testo, valore)));
        scelte('contratto', Object.entries(CONTRATTI), 'Scegli');
        scelte('livello', LIVELLI.map(livello => [livello, livello]), 'Nessuno');
    }

    collega() {
        const { form, nodi } = this;
        form.addEventListener('submit', evento => {
            evento.preventDefault();
            void this.invia();
        });
        form.addEventListener('input', evento => {
            if (nodi.periodo.contains(evento.target)) return;
            this.modificato = true;
            this.aggiornaVerifiche();
        });
        nodi.anno.addEventListener('change', () => {
            const attuale = this.modulo?.trimestre;
            if (!attuale || !this.periodi) return;
            void this.apri(this.periodi.nellAnno(Number(nodi.anno.value), attuale.numero));
        });
        for (const pulsante of nodi.trimestri) {
            pulsante.addEventListener('click', () => {
                const attuale = this.modulo?.trimestre;
                const numero = Number(pulsante.dataset.trimestre);
                if (!attuale || pulsante.disabled || numero === attuale.numero) return;
                void this.apri({ anno: attuale.anno, numero });
            });
        }
        nodi.rettifica.addEventListener('click', () => {
            this.rettifica = true;
            this.aggiornaStato();
            form.querySelector('.mon-campi input:not([type="hidden"])')?.focus();
        });
        nodi.annulla.addEventListener('click', () => {
            pulisciErroriForm(form);
            this.mostra(this.modulo);
            nodi.rettifica.focus();
        });
        nodi.modifica?.addEventListener('click', () => {
            this.modificaInquadramento = true;
            this.aggiornaStato();
            form.elements.namedItem('luogoNascita').focus();
        });
    }

    /**
     * Apre il modulo di un trimestre; se ci sono numeri scritti e non inviati chiede prima di perderli. Durante un
     * salvataggio il trimestre non cambia, da nessun percorso: l'esito resta di quello inviato.
     */
    async apri(trimestre) {
        const attuale = this.modulo?.trimestre;
        if (this.inCorso) {
            if (attuale) this.mostraPeriodo(attuale);
            return undefined;
        }
        if (this.modificato && attuale && !await confermaOperazione({
            titolo: 'Cambiare trimestre?', azione: 'Cambia', pericolo: true,
            testo: `I dati scritti per il ${nomeTrimestre(attuale)} e non ancora inviati andranno persi.`
        })) {
            this.mostraPeriodo(attuale);
            return undefined;
        }
        return this.carica(trimestre);
    }

    /** Legge il modulo di un trimestre; senza trimestre il server propone l'ultimo concluso. */
    async carica(trimestre = null) {
        const richiesta = ++this.progressivo;
        const { nodi } = this;
        nodi.campi.disabled = true;
        nodi.inviata.hidden = true;
        pulisciErroriForm(this.form);
        mostraEsito(nodi.esito, '');
        mostraAttesa(nodi.stato, 'Caricamento della scheda');
        const query = trimestre ? `?anno=${trimestre.anno}&trimestre=${trimestre.numero}` : '';
        try {
            const modulo = await api(`${SCHEDE}/modulo${query}`, { condividi: false });
            if (richiesta !== this.progressivo) return;
            mostraEsito(nodi.stato, '');
            this.mostra(modulo);
        } catch (causa) {
            if (richiesta !== this.progressivo) return;
            mostraEsito(nodi.stato, messaggioErrore(causa), { errore: true, mostraLogin: causa?.stato === 401 });
        }
    }

    /**
     * Rilettura automatica dello stesso trimestre, per un invio da un altro dispositivo o le rettifiche aperte o chiuse
     * dal Banco. Non tocca un modulo che si sta usando: numeri scritti e non inviati, rettifica aperta, salvataggio in
     * corso o un campo con il fuoco; in quei casi il modulo resta com'è e la prossima novità lo rilegge.
     */
    async rileggi({ automatica = false } = {}) {
        if (!this.modulo || !this.fermo()) return;
        const { trimestre } = this.modulo;
        const richiesta = this.progressivo;
        const modulo = await api(`${SCHEDE}/modulo?anno=${trimestre.anno}&trimestre=${trimestre.numero}`,
            { condividi: false, automatica });
        if (richiesta !== this.progressivo || !this.fermo()) return;
        this.mostra(modulo);
    }

    fermo() {
        const attivo = this.form.ownerDocument?.activeElement;
        return !this.modificato && !this.inCorso && !this.rettifica && !this.modificaInquadramento
            && !(attivo && !this.nodi.periodo.contains(attivo) && this.form.contains?.(attivo));
    }

    mostra(modulo) {
        const { nodi } = this;
        this.modulo = modulo;
        this.rettifica = false;
        this.modificaInquadramento = false;
        this.modificato = false;
        const { trimestre } = modulo;
        if (modulo.ultimoConcluso) {
            const recupero = modulo.rettifica?.aperta ? modulo.primo ?? null : null;
            this.periodi = periodiApribili(modulo.ultimoConcluso, modulo.inviati ?? [], recupero);
        }
        nodi.titolo.textContent = `${this.testi.titolo} ${nomeTrimestre(trimestre)}`;
        nodi.mesi.textContent = mesiTrimestre(trimestre);
        this.mostraPeriodo(trimestre);
        this.scriviValori(modulo.inviata ?? { inquadramento: modulo.inquadramento });
        this.aggiornaStato();
    }

    /** Modificabile, in sola lettura o in rettifica, secondo la scheda inviata e la finestra delle rettifiche. */
    aggiornaStato() {
        const { nodi, testi, modulo } = this;
        const { inviata } = modulo;
        const modificabile = !inviata || this.rettifica;
        nodi.campi.disabled = !modificabile;
        nodi.inviata.hidden = !inviata;
        if (inviata) {
            const disponibilita = descriviDisponibilita(modulo.rettifica, testi);
            nodi.quando.textContent = `Inviata ${ilGiorno(formattaDataOra(inviata.inviataIl))}`
                + (inviata.rettificataIl ? `, rettificata ${ilGiorno(formattaDataOra(inviata.rettificataIl))}` : '');
            nodi.testoRettifica.textContent = this.rettifica
                ? 'Correggi i dati e salva: la rettifica sostituisce quelli inviati.' : disponibilita.testo;
            nodi.inviata.dataset.stato = disponibilita.stato;
            nodi.rettifica.hidden = this.rettifica;
            nodi.rettifica.disabled = !modulo.rettifica?.aperta;
            nodi.scarica.href = `${SCHEDE}/${encodeURIComponent(inviata.id)}/excel`;
        }
        nodi.invia.textContent = this.rettifica ? 'Salva la rettifica' : testi.invia;
        nodi.invia.disabled = this.inCorso || !this.inviabile;
        nodi.annulla.hidden = !this.rettifica;
        nodi.nota.textContent = this.rettifica ? '' : testi.nota;
        nodi.invio.hidden = !modificabile;
        if (this.tipo === 'OPERATORE') this.aggiornaInquadramento(modificabile);
    }

    /**
     * Se il server ha i dati anagrafici dell'operatore: con il monitoraggio su un servizio a parte può non riuscire a
     * leggerli e lo dice con {@code anagraficaDisponibile: false}. Senza il campo ci sono.
     */
    get anagraficaDisponibile() {
        return this.modulo?.anagraficaDisponibile !== false;
    }

    /** La scheda dell'operatore non parte senza i suoi dati anagrafici: si invia quando tornano disponibili. */
    get inviabile() {
        return this.tipo !== 'OPERATORE' || this.anagraficaDisponibile;
    }

    /** Senza un inquadramento già noto i campi sono aperti; altrimenti si aprono con «Modifica». */
    aggiornaInquadramento(modificabile) {
        const { nodi, modulo } = this;
        const noto = modulo.inviata?.inquadramento ?? modulo.inquadramento;
        const aperto = modificabile && (!noto || this.modificaInquadramento);
        nodi.inquadramento.hidden = !aperto;
        nodi.modifica.hidden = !modificabile || !noto || this.modificaInquadramento;
        nodi.modifica.setAttribute('aria-expanded', String(aperto));
        const anagrafica = modulo.inviata?.anagrafica ?? modulo.anagrafica;
        const voci = this.anagraficaDisponibile
            ? [['Nome e cognome', [anagrafica?.nome, anagrafica?.cognome].filter(Boolean).join(' ') || '—'],
                ['Codice fiscale', anagrafica?.codiceFiscale || null]]
            : [['Nome, cognome e codice fiscale', null, ANAGRAFICA_NON_DISPONIBILE]];
        if (noto && !aperto) {
            voci.push(['Nato a', `${noto.luogoNascita}, ${formattaData(noto.dataNascita)}`],
                ['Contratto', CONTRATTI[noto.contratto]], ['Livello', noto.livello ?? 'Nessuno'],
                ['Costo orario lordo', formattaEuro(noto.costoOrario)]);
        }
        nodi.datiFissi.replaceChildren(...voci.map(([termine, valore, assente = DATO_MANCANTE]) => {
            const riga = el('div');
            const dato = el('dd', valore ?? assente);
            if (valore == null) dato.className = 'manca';
            riga.append(el('dt', termine), dato);
            return riga;
        }));
    }

    scriviValori(dati) {
        const campi = this.form.elements;
        for (const { gruppo, voci } of GRUPPI) {
            for (const { campo } of voci) {
                campi.namedItem(nomeVoce(gruppo, campo)).value = dati?.attivita?.[gruppo]?.[campo] ?? '';
            }
        }
        if (this.tipo === 'OPERATORE') {
            const inquadramento = dati?.inquadramento ?? {};
            for (const nome of INQUADRAMENTO) {
                const valore = inquadramento[nome];
                campi.namedItem(nome).value = nome === 'costoOrario' ? scriviDecimale(valore) : valore ?? '';
            }
            this.voci?.mostra(this.modulo?.figure ?? [], dati?.figure ?? []);
        }
        this.aggiornaVerifiche();
    }

    /**
     * I dati del modulo nella forma del server, con gli errori di formato per campo (stesse chiavi del server).
     *
     * @returns {{dati: object, errori: Record<string, string>}}
     */
    leggiValori() {
        const campi = this.form.elements;
        const errori = {};
        const numero = (percorso, nome, leggi, messaggio) => {
            const valore = leggi(campi.namedItem(nome).value);
            if (Number.isNaN(valore)) errori[percorso] = messaggio;
            return valore;
        };
        const attivita = Object.fromEntries(GRUPPI.map(({ gruppo, voci }) => [gruppo, Object.fromEntries(voci.map(
            ({ campo }) => [campo, numero(`attivita.${gruppo}.${campo}`, nomeVoce(gruppo, campo), leggiIntero,
                ERRORE_INTERO)]))]));
        if (this.tipo !== 'OPERATORE') return { dati: { attivita }, errori };
        const testo = nome => campi.namedItem(nome).value.trim() || null;
        const inquadramento = Object.fromEntries(INQUADRAMENTO.map(nome => [nome, nome === 'costoOrario'
            ? numero('inquadramento.costoOrario', nome, leggiDecimale, ERRORE_DECIMALE) : testo(nome)]));
        const voci = this.voci?.leggi() ?? { figure: [], errori: {} };
        return { dati: { inquadramento, figure: voci.figure, attivita }, errori: { ...errori, ...voci.errori } };
    }

    /** Somma dei destinatari, verifica delle fasce d'età, limite dei «di cui» e ore delle figure, mentre si scrive. */
    aggiornaVerifiche() {
        this.voci?.aggiorna();
        const { somma, verifica, nota } = this.verifiche;
        const totali = quadrature(this.leggiValori().dati.attivita);
        somma.textContent = totali.destinatari == null ? '—' : formattaNumero(totali.destinatari);
        nota.textContent = totali.destinatari == null ? 'Ogni numero non può superare i destinatari finali.'
            : `Ogni numero non può superare ${formattaNumero(totali.destinatari)}.`;
        const esito = verificaEta(totali);
        verifica.textContent = esito?.testo ?? '';
        verifica.classList.toggle('verifica-ok', esito?.valida === true);
        verifica.classList.toggle('verifica-no', esito?.valida === false);
    }

    /** Errori per campo, del server o del controllo di formato; la somma delle fasce va nella loro verifica. */
    mostraErrori(campi) {
        const { 'attivita.eta': eta, ...altri } = campi;
        const perCampo = {};
        for (const [percorso, testo] of Object.entries(altri)) {
            const nome = campoDelModulo(percorso);
            perCampo[nome] = perCampo[nome] ? `${perCampo[nome]} ${testo}` : testo;
        }
        if (this.tipo === 'OPERATORE' && INQUADRAMENTO.some(nome => nome in perCampo)) {
            this.modificaInquadramento = true;
            this.aggiornaStato();
        }
        if (eta) {
            const { verifica, fasce } = this.verifiche;
            verifica.textContent = eta;
            verifica.classList.remove('verifica-ok');
            verifica.classList.add('verifica-no');
            for (const input of fasce.querySelectorAll('input')) input.setAttribute('aria-invalid', 'true');
        }
        mostraErroriForm(this.form, perCampo);
        if (eta && !Object.keys(perCampo).length) this.verifiche.fasce.querySelector('input')?.focus();
    }

    async invia() {
        const { nodi, modulo } = this;
        if (this.inCorso || !modulo || nodi.campi.disabled || !this.inviabile) return;
        pulisciErroriForm(this.form);
        mostraEsito(nodi.esito, '');
        const { dati, errori } = this.leggiValori();
        if (Object.keys(errori).length) {
            this.mostraErrori(errori);
            mostraEsito(nodi.esito, 'Controlla i campi evidenziati.', { errore: true });
            return;
        }
        const { trimestre, inviata } = modulo;
        const rettifica = this.rettifica;
        const indirizzo = rettifica
            ? `${SCHEDE}/${encodeURIComponent(inviata.id)}?versione=${inviata.versione}`
            : `${SCHEDE}?anno=${trimestre.anno}&trimestre=${trimestre.numero}`;
        const richiesta = this.progressivo;
        const chiamata = conSchedaRegistrata({ method: rettifica ? 'PUT' : 'POST', body: dati });
        this.salvataggio(true);
        try {
            const scheda = await api(indirizzo, chiamata.opzioni);
            this.dopoInvio();
            if (richiesta !== this.progressivo) return;
            this.mostra({ ...modulo, inviata: scheda });
            mostraEsito(nodi.esito, rettifica ? 'Rettifica salvata.' : this.testi.inviata);
            nodi.esito.focus();
        } catch (causa) {
            const registrata = causa instanceof ErroreHttp && causa.stato === 409 ? chiamata.registrata() : null;
            if (registrata) this.dopoInvio();
            if (richiesta !== this.progressivo) return;
            if (registrata) {
                this.mostraRegistrata(modulo, registrata, rettifica ? causa : null);
                return;
            }
            nodi.campi.disabled = false;
            if (causa instanceof ErroreHttp && Object.keys(causa.campi).length) this.mostraErrori(causa.campi);
            mostraEsito(nodi.esito, messaggioErrore(causa, { preferisciServerSu409: true }),
                { errore: true, mostraLogin: causa?.stato === 401 });
            if (!(causa instanceof ErroreHttp) || !Object.keys(causa.campi).length) nodi.esito.focus();
        } finally {
            this.salvataggio(false);
        }
    }

    /**
     * La scheda che il server ha già registrato, arrivata con il conflitto di un invio o di una rettifica. Per un invio
     * è quella del trimestre già ricevuta, per esempio da un altro dispositivo: si mostra come quella letta con il
     * modulo, con il giorno in cui è arrivata. Per una rettifica è quella in vigore: si mostrano i suoi dati con il
     * testo del conflitto, e la prossima rettifica parte dalla sua versione.
     *
     * @param {Error|null} conflitto l'errore della rettifica; nessuno per un invio
     */
    mostraRegistrata(modulo, scheda, conflitto) {
        const { nodi } = this;
        this.mostra({ ...modulo, inviata: scheda });
        if (conflitto) {
            mostraEsito(nodi.esito, messaggioErrore(conflitto, { preferisciServerSu409: true }), { errore: true });
        } else mostraEsito(nodi.esito, `${this.testi.ricevuta} ${ilGiorno(formattaDataOra(scheda.inviataIl))}`);
        nodi.esito.focus();
    }

    /**
     * Durante il salvataggio i campi e il trimestre non si cambiano. L'esito vale solo per il modulo letto da
     * {@link carica} nella stessa generazione: se nel frattempo se n'è letto un altro, l'esito non lo tocca.
     */
    salvataggio(inCorso) {
        const { nodi } = this;
        this.inCorso = inCorso;
        nodi.invia.disabled = inCorso || !this.inviabile;
        if (this.modulo) this.mostraPeriodo(this.modulo.trimestre);
        if (inCorso) nodi.campi.disabled = true;
    }
}

function rigaInviata(scheda, apri) {
    const riga = el('article', null, 'mon-riga');
    const testo = el('div');
    const nome = nomeTrimestre(scheda.trimestre);
    const titolo = el('button', nome, 'riga-apri');
    titolo.type = 'button';
    titolo.addEventListener('click', () => apri(scheda.trimestre));
    const quando = scheda.rettificataIl ? `Rettificata ${ilGiorno(formattaDataOra(scheda.rettificataIl))}`
        : `Inviata ${ilGiorno(formattaDataOra(scheda.inviataIl))}`;
    testo.append(titolo, el('span', quando, 'picus-meta'));
    riga.append(testo, linkScarica(`${SCHEDE}/${encodeURIComponent(scheda.id)}/excel`, `Scarica in Excel: ${nome}`));
    return riga;
}

/**
 * Collega modulo e schede inviate di operatori e OPT. Il modulo si legge la prima volta che la sezione si vede,
 * l'elenco la prima volta che si apre la sua scheda; dopo un invio l'elenco già letto si aggiorna. Le novità del
 * monitoraggio (un invio da un altro dispositivo, le rettifiche aperte o chiuse dal Banco) rileggono da sole quello
 * già letto, senza toccare un modulo che si sta compilando.
 *
 * @param {Document} [documento]
 * @param {{segui?: typeof iscrivi}} [dipendenze] per i test
 * @returns {ModuloScheda|undefined} il modulo, se la pagina lo contiene
 */
export function initSchedaTrimestrale(documento = document, { segui = iscrivi } = {}) {
    const form = documento.getElementById('scheda-trimestrale');
    if (!form) return undefined;
    const tipo = form.dataset.tipo === 'OPT' ? 'OPT' : 'OPERATORE';
    const modulo = new ModuloScheda(form, tipo);
    const sezione = form.closest?.('.area-panel') ?? null;
    const vistaElenco = documento.getElementById('scheda-view-inviate');
    const contenitore = documento.getElementById('schede-inviate');
    const utente = documento.body?.dataset?.utente;
    const apri = trimestre => {
        documento.getElementById('scheda-tab-compila')?.click();
        void modulo.apri(trimestre);
    };
    const elenco = new ElencoPaginato(contenitore, {
        leggi: async (parametri, { automatica = false } = {}) => {
            const pagina = await api(`${SCHEDE}/mie?${parametri}`, { automatica });
            return { ...pagina, righe: pagina.elementi.map(scheda => rigaInviata(scheda, apri)) };
        },
        filtri: [{ chiave: 'anno', etichetta: 'Anno', voci: [] }],
        primaDiMostrare: ({ anni }) => elenco.vociFiltro('anno', anni.map(anno => [anno, String(anno)])),
        nomi: TESTI[tipo].nomi,
        vuoto: TESTI[tipo].vuoto,
        chiaveStato: utente ? `picus.lista.${utente}.schede-inviate` : null
    });
    // L'elenco si filtra solo per anno: la ricerca per parole non serve.
    elenco.ricerca.parentElement.hidden = true;
    let moduloLetto = false;
    let elencoLetto = false;
    modulo.dopoInvio = () => { if (elencoLetto) void elenco.carica(); };
    const mostraSeVisibile = () => {
        if (!sezione || sezione.hidden) return;
        if (!moduloLetto) {
            moduloLetto = true;
            void modulo.carica();
        }
        if (!elencoLetto && vistaElenco && !vistaElenco.hidden) {
            elencoLetto = true;
            void elenco.carica();
        }
    };
    for (const evento of [EVENTI.SEZIONE_MOSTRATA, EVENTI.SCHEDA_MOSTRATA]) ascolta(evento, mostraSeVisibile, { documento });
    segui('monitoraggio', ({ automatica } = {}) => Promise.all([
        moduloLetto ? modulo.rileggi({ automatica }) : null,
        elencoLetto ? elenco.aggiorna({ automatica }) : null
    ]));
    return modulo;
}
