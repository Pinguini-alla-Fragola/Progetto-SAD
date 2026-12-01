import { api, ErroreHttp } from './area-client.js';
import { renderList, listRow } from './list-view.js';
import { ultimoTrimestreConcluso } from './periodo-monitoraggio.js';
import { recordScheda } from './scheda-dettaglio.js';
import { el } from './dom.js';
import { mostraEsito, pulisciErroriForm, mostraErroreSuControllo } from './esiti-form.js';

const MASSIMO_CONTEGGIO_SCHEDA = 9_223_372_036_854_775_807n;

/**
 * Normalizza e valida un conteggio intero non negativo fino a Long.MAX_VALUE (#172, #179)
 * evitando perdita di precisione oltre Number.MAX_SAFE_INTEGER.
 */
export function valoreConteggioScheda(testo) {
    const pulito = String(testo ?? '').trim();
    if (!/^[0-9]{1,19}$/.test(pulito)) {
        throw new Error('Inserisci un conteggio intero non negativo');
    }
    const valore = BigInt(pulito);
    if (valore > MASSIMO_CONTEGGIO_SCHEDA) {
        throw new Error('Il conteggio supera il valore massimo consentito (9223372036854775807)');
    }
    return valore <= BigInt(Number.MAX_SAFE_INTEGER) ? Number(valore) : valore.toString();
}

/**
 * Normalizza e valida un decimale non negativo entro 13 cifre intere e 6 decimali
 * conservandolo come testo esatto per evitare perdita di precisione in IEEE-754.
 */
export function normalizzaDecimaleScheda(testo, etichetta) {
    const pulito = String(testo ?? '').trim().replace(',', '.');
    if (!/^[0-9]+(?:\.[0-9]+)?$/.test(pulito)) {
        throw new Error(`Usa un numero non negativo valido per ${etichetta}`);
    }
    const [interaGrezza, decimale = ''] = pulito.split('.');
    const intera = interaGrezza.replace(/^0+(?=[0-9])/, '');
    const cifreIntere = intera === '0' ? 0 : intera.length;
    if (cifreIntere > 13 || decimale.length > 6) {
        throw new Error('Usa un numero non negativo con al massimo 13 cifre intere e 6 decimali');
    }
    return pulito.includes('.') ? `${intera}.${decimale}` : intera;
}

/**
 * Serializza l'oggetto di invio preservando i token numerici esatti per {@code ore} e
 * {@code costoOrarioLordo}, lasciando a {@code JSON.stringify} la serializzazione dei campi restanti.
 */
export function serializzaInvioScheda(dati) {
    const campiBase = JSON.stringify({
        nome: dati.nome,
        cognome: dati.cognome,
        luogoNascita: dati.luogoNascita,
        dataNascita: dati.dataNascita,
        codiceFiscale: dati.codiceFiscale,
        qualifica: dati.qualifica,
        tipologiaContratto: dati.tipologiaContratto,
        areaLivello: dati.areaLivello
    });
    const vociJson = Object.entries(dati.conteggi || {})
        .map(([codice, valore]) => {
            const token = (typeof valore === 'number' && Number.isSafeInteger(valore) && valore >= 0)
                ? String(valore)
                : (typeof valore === 'string' && /^[0-9]+$/.test(valore) ? valore : JSON.stringify(valore));
            return `${JSON.stringify(codice)}:${token}`;
        })
        .join(',');
    return `${campiBase.slice(0, -1)},"ore":${dati.ore},"costoOrarioLordo":${dati.costoOrarioLordo},"conteggi":{${vociJson}}}`;
}

/** Collega compilazione e consultazione delle schede personali trimestrali dell'Operatore (#179). */
export function initSchedeOperatore() {
    const form = document.getElementById('scheda');
    const vociContenitore = document.getElementById('voci-scheda');
    const storicoEl = document.getElementById('schede-mie');
    if (!form || !vociContenitore || !storicoEl) return;
    if (form.dataset?.schedeOperatoreAttivo === 'true') return;
    if (form.dataset) form.dataset.schedeOperatoreAttivo = 'true';

    const campiInvioFieldset = document.getElementById('scheda-campi-invio');
    const infoConfigEl = document.getElementById('scheda-configurazione-info');
    const esitoFormEl = document.getElementById('scheda-esito') || form.querySelector('.picus-esito');
    const esitoStoricoEl = document.getElementById('schede-mie-esito');
    const btnAggiornaStorico = document.getElementById('schede-mie-aggiorna');
    const submitBtn = form.querySelector('button[type="submit"]');
    const inputAnno = form.elements.anno;
    const selectTrimestre = form.elements.trimestre;

    if (document.body?.dataset?.skeleton === 'true') {
        if (campiInvioFieldset) campiInvioFieldset.disabled = true;
        if (inputAnno) inputAnno.disabled = true;
        if (selectTrimestre) selectTrimestre.disabled = true;
        if (btnAggiornaStorico) btnAggiornaStorico.disabled = true;
        mostraEsito(esitoFormEl, 'Compilazione scheda trimestrale non disponibile nel profilo skeleton.');
        mostraEsito(esitoStoricoEl, 'Storico schede non disponibile nel profilo skeleton.');
        return;
    }

    const periodoIniziale = ultimoTrimestreConcluso();
    if (inputAnno) inputAnno.value = String(periodoIniziale.anno);
    if (selectTrimestre) selectTrimestre.value = String(periodoIniziale.trimestre);

    let moduloCorrente = null;
    let periodoModuloCaricato = '';
    let progressivoModulo = 0;
    let progressivoStorico = 0;
    let invioInCorso = false;
    const dettagliCache = new Map();

    const leggiPeriodoForm = () => ({
        annoRaw: String(inputAnno?.value ?? '').trim(),
        trimestreRaw: String(selectTrimestre?.value ?? '').trim()
    });

    const renderVociCategorie = categorie => {
        vociContenitore.replaceChildren();
        if (!Array.isArray(categorie) || categorie.length === 0) {
            vociContenitore.append(el(
                'p',
                'Per questo trimestre puoi inviare la scheda senza conteggi.',
                'picus-meta'
            ));
            return;
        }
        const ordinate = [...categorie].sort((a, b) => (a.ordine ?? 0) - (b.ordine ?? 0));
        for (const cat of ordinate) {
            const riga = el('div', null, 'count-row');
            const infoBox = el('div');
            infoBox.append(el('strong', cat.descrizione || cat.codice));
            if (cat.definizione) infoBox.append(el('p', cat.definizione, 'picus-meta'));

            const labelVal = el('label', null, 'campo');
            labelVal.append(el('span', `Conteggio per ${cat.descrizione || cat.codice}`, 'sr-only'));
            const input = document.createElement('input');
            input.className = 'form-control';
            input.type = 'text';
            input.inputMode = 'numeric';
            input.pattern = '[0-9]+';
            input.placeholder = '0';
            input.dataset.categoria = cat.codice;
            input.name = `conteggio_${cat.codice}`;
            labelVal.append(input);

            riga.append(infoBox, labelVal);
            vociContenitore.append(riga);
        }
    };

    const sincronizzaCampiDaModulo = campiModulo => {
        if (!Array.isArray(campiModulo)) return;
        for (const campo of campiModulo) {
            const controllo = form.elements?.[campo.nome];
            if (controllo && 'required' in controllo) {
                controllo.required = Boolean(campo.obbligatorio);
            }
        }
    };

    const caricaModuloPeriodo = async () => {
        const { annoRaw, trimestreRaw } = leggiPeriodoForm();
        const richiesta = ++progressivoModulo;
        moduloCorrente = null;
        periodoModuloCaricato = '';
        pulisciErroriForm(form);
        mostraEsito(esitoFormEl, '');

        if (!/^[1-9][0-9]*$/.test(annoRaw) || !['1', '2', '3', '4'].includes(trimestreRaw)) {
            if (campiInvioFieldset) campiInvioFieldset.disabled = true;
            if (infoConfigEl) infoConfigEl.textContent = 'Indica anno positivo e trimestre da 1 a 4.';
            vociContenitore.replaceChildren();
            return false;
        }

        if (campiInvioFieldset) campiInvioFieldset.disabled = true;
        if (infoConfigEl) infoConfigEl.textContent = 'Caricamento del modulo…';

        try {
            const params = new URLSearchParams({ anno: annoRaw, trimestre: trimestreRaw });
            const modulo = await api(`/api/monitoraggio/schede-operatore/modulo?${params}`);
            if (richiesta !== progressivoModulo) return false;

            moduloCorrente = modulo;
            periodoModuloCaricato = `${annoRaw}-${trimestreRaw}`;
            sincronizzaCampiDaModulo(modulo.campi);

            const conf = modulo.configurazioneCategorie || {};
            if (infoConfigEl) infoConfigEl.textContent = '';
            renderVociCategorie(conf.categorie || []);
            if (campiInvioFieldset) campiInvioFieldset.disabled = false;
            return true;
        } catch (causa) {
            if (richiesta !== progressivoModulo) return false;
            if (campiInvioFieldset) campiInvioFieldset.disabled = true;
            vociContenitore.replaceChildren();
            if (causa instanceof ErroreHttp && causa.stato === 409) {
                const msg409 = causa.messaggioServer || causa.message;
                if (infoConfigEl) infoConfigEl.textContent = msg409;
                mostraEsito(esitoFormEl, msg409, { errore: true });
            } else {
                const msg = causa?.message || 'Impossibile caricare il modulo del trimestre selezionato.';
                if (infoConfigEl) infoConfigEl.textContent = msg;
                mostraEsito(esitoFormEl, msg, { errore: true, mostraLogin: causa?.stato === 401 });
            }
            if (causa?.campi) {
                for (const [campo, testo] of Object.entries(causa.campi)) {
                    mostraErroreSuControllo(form.elements?.[campo], testo);
                }
            }
            return false;
        }
    };

    const caricaStorico = async () => {
        const richiesta = ++progressivoStorico;
        dettagliCache.clear();
        if (btnAggiornaStorico) btnAggiornaStorico.disabled = true;
        storicoEl.setAttribute('aria-busy', 'true');
        mostraEsito(esitoStoricoEl, 'Caricamento schede inviate…');

        try {
            const schede = await api('/api/monitoraggio/schede-operatore/mie');
            if (richiesta !== progressivoStorico) return;
            const elenco = Array.isArray(schede) ? schede : [];
            const ordinate = [...elenco].sort((a, b) =>
                new Date(b.inviataIl || 0) - new Date(a.inviataIl || 0) || String(a.id).localeCompare(String(b.id))
            );
            const righe = ordinate.map(sintesi => {
                const periodoTesto = `${sintesi.trimestre?.anno ?? '—'} · ${sintesi.trimestre?.numero ?? '—'}º trimestre`;
                const nodo = recordScheda({
                    sintesi,
                    titolo: `Scheda ${periodoTesto}`,
                    meta: `ID ${sintesi.id}`,
                    etichetta: `scheda ${periodoTesto}`,
                    cache: dettagliCache,
                    attuale: () => richiesta === progressivoStorico,
                    conRettifica: true,
                    messaggioErrore: 'Impossibile aprire il dettaglio della scheda.'
                });
                return listRow(nodo, {
                    text: `${periodoTesto} ${sintesi.id}`,
                    filters: { anno: String(sintesi.trimestre?.anno ?? '') },
                    data: sintesi
                });
            });

            renderList(storicoEl, righe, {
                searchLabel: 'Cerca tra le schede inviate',
                placeholder: 'Anno o identificativo',
                filters: [{ key: 'anno', label: 'Anno' }],
                empty: 'Non hai ancora inviato schede personali trimestrali.'
            });
            mostraEsito(esitoStoricoEl, '');
        } catch (causa) {
            if (richiesta !== progressivoStorico) return;
            mostraEsito(esitoStoricoEl, causa?.message || 'Impossibile caricare le schede inviate.', {
                errore: true,
                mostraLogin: causa?.stato === 401
            });
        } finally {
            if (richiesta === progressivoStorico) {
                storicoEl.setAttribute('aria-busy', 'false');
                if (btnAggiornaStorico) btnAggiornaStorico.disabled = false;
            }
        }
    };

    inputAnno?.addEventListener('input', () => {
        if (invioInCorso) return;
        if (/^[1-9][0-9]{3}$/.test(String(inputAnno.value ?? '').trim())) {
            void caricaModuloPeriodo();
        } else {
            pulisciErroriForm(form);
            mostraEsito(esitoFormEl, '');
            if (campiInvioFieldset) campiInvioFieldset.disabled = true;
        }
    });
    inputAnno?.addEventListener('change', () => {
        if (!invioInCorso) void caricaModuloPeriodo();
    });
    selectTrimestre?.addEventListener('change', () => {
        if (!invioInCorso) void caricaModuloPeriodo();
    });
    btnAggiornaStorico?.addEventListener('click', () => caricaStorico());
    document.getElementById('scheda-tab-inviate')?.addEventListener('click', () => caricaStorico());

    const testoFacoltativo = nome => {
        const valore = String(form.elements?.[nome]?.value ?? '').trim();
        return valore === '' ? null : valore;
    };

    const impostaBloccoInvio = bloccato => {
        if (submitBtn) submitBtn.disabled = bloccato;
        if (inputAnno) inputAnno.disabled = bloccato;
        if (selectTrimestre) selectTrimestre.disabled = bloccato;
        if (campiInvioFieldset) campiInvioFieldset.disabled = bloccato || !moduloCorrente;
        if (form.elements) {
            for (const ctrl of Object.values(form.elements)) {
                if (ctrl && typeof ctrl === 'object' && ctrl !== campiInvioFieldset && 'disabled' in ctrl) {
                    ctrl.disabled = bloccato;
                }
            }
        }
        for (const input of vociContenitore.querySelectorAll('input[data-categoria]')) {
            input.disabled = bloccato;
        }
    };

    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (invioInCorso) return;

        const { annoRaw, trimestreRaw } = leggiPeriodoForm();
        if (periodoModuloCaricato !== `${annoRaw}-${trimestreRaw}` || !moduloCorrente) {
            const ok = await caricaModuloPeriodo();
            if (!ok) return;
        }

        pulisciErroriForm(form);
        mostraEsito(esitoFormEl, '');

        const erroriLocali = [];
        let ore;
        try {
            ore = normalizzaDecimaleScheda(form.elements.ore?.value, 'le ore lavorate');
        } catch (err) {
            erroriLocali.push([form.elements.ore, err.message]);
        }
        let costoOrarioLordo;
        try {
            costoOrarioLordo = normalizzaDecimaleScheda(form.elements.costoOrarioLordo?.value, 'il costo orario lordo');
        } catch (err) {
            erroriLocali.push([form.elements.costoOrarioLordo, err.message]);
        }

        const dataNascitaRaw = String(form.elements.dataNascita?.value ?? '').trim();
        if (dataNascitaRaw && !/^\d{4}-\d{2}-\d{2}$/.test(dataNascitaRaw)) {
            erroriLocali.push([form.elements.dataNascita, 'Indica una data valida (AAAA-MM-GG)']);
        }

        const conteggi = {};
        const ammesse = new Set((moduloCorrente?.configurazioneCategorie?.categorie || []).map(c => c.codice));
        for (const input of vociContenitore.querySelectorAll('input[data-categoria]')) {
            const codice = input.dataset.categoria;
            if (!ammesse.has(codice)) continue;
            const raw = String(input.value ?? '').trim();
            if (raw === '') continue;
            try {
                conteggi[codice] = valoreConteggioScheda(raw);
            } catch (err) {
                erroriLocali.push([input, err.message]);
            }
        }

        if (erroriLocali.length > 0) {
            for (const [ctrl, msg] of erroriLocali) mostraErroreSuControllo(ctrl, msg);
            mostraEsito(esitoFormEl, 'Controlla i campi evidenziati della scheda.', { errore: true });
            erroriLocali[0][0]?.focus?.();
            return;
        }

        const corpoJson = serializzaInvioScheda({
            nome: testoFacoltativo('nome'),
            cognome: testoFacoltativo('cognome'),
            luogoNascita: testoFacoltativo('luogoNascita'),
            dataNascita: dataNascitaRaw || null,
            codiceFiscale: testoFacoltativo('codiceFiscale'),
            qualifica: testoFacoltativo('qualifica'),
            tipologiaContratto: testoFacoltativo('tipologiaContratto'),
            areaLivello: testoFacoltativo('areaLivello'),
            ore,
            costoOrarioLordo,
            conteggi
        });

        invioInCorso = true;
        impostaBloccoInvio(true);
        mostraEsito(esitoFormEl, 'Invio della scheda in corso…');

        try {
            const params = new URLSearchParams({ anno: annoRaw, trimestre: trimestreRaw });
            const ricevuta = await api(`/api/monitoraggio/schede-operatore?${params}`, {
                method: 'POST',
                body: corpoJson,
                bodyJson: true
            });
            const periodoCorrente = leggiPeriodoForm();
            if (`${periodoCorrente.annoRaw}-${periodoCorrente.trimestreRaw}` === `${annoRaw}-${trimestreRaw}`) {
                for (const input of vociContenitore.querySelectorAll('input[data-categoria]')) {
                    input.value = '';
                }
            }
            const trimReg = ricevuta?.trimestre;
            mostraEsito(
                esitoFormEl,
                `Scheda registrata per ${trimReg?.anno ?? annoRaw} · ${trimReg?.numero ?? trimestreRaw}º trimestre (ID ${ricevuta?.id ?? '—'}).`
            );
            await caricaStorico();
        } catch (causa) {
            if (causa instanceof ErroreHttp && causa.stato === 409) {
                mostraEsito(esitoFormEl, causa.messaggioServer || causa.message, { errore: true });
            } else {
                mostraEsito(esitoFormEl, causa?.message || 'Impossibile inviare la scheda.', {
                    errore: true,
                    mostraLogin: causa?.stato === 401
                });
            }
            if (causa?.campi) {
                let primo = null;
                for (const [campo, testo] of Object.entries(causa.campi)) {
                    const controllo = form.elements?.[campo];
                    if (controllo) {
                        mostraErroreSuControllo(controllo, testo);
                        if (!primo) primo = controllo;
                    } else if (campo === 'conteggi') {
                        mostraEsito(esitoFormEl, testo, { errore: true });
                    }
                }
                primo?.focus?.();
            }
        } finally {
            invioInCorso = false;
            impostaBloccoInvio(false);
        }
    });

    return Promise.all([caricaModuloPeriodo(), caricaStorico()]);
}
