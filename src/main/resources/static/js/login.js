const form = document.getElementById('formLogin');
const email = document.getElementById('email');
const password = document.getElementById('password');
const button = document.getElementById('btnLogin');

for (const profilo of document.querySelectorAll('.demo-pill-btn[data-email]')) {
    profilo.addEventListener('click', () => {
        email.value = profilo.dataset.email;
        password.focus();
    });
}

// Il link di un avviso email apre una sezione della dashboard (#comunicazioni): l'azione del modulo la conserva,
// così dopo l'accesso il browser la riapre.
if (/^#[a-z-]+$/.test(location.hash)) form.action = form.getAttribute('action') + location.hash;

form.addEventListener('submit', () => {
    button.disabled = true;
    button.textContent = 'Accesso in corso…';
});

window.addEventListener('pageshow', () => {
    button.disabled = false;
    button.textContent = 'Accedi';
});

document.getElementById('esito-recupero')?.focus();
