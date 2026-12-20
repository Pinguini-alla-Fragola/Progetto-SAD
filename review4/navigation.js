const slides = Array.from(document.querySelectorAll('.slide'));
const controls = document.querySelector('.controls');
const progress = document.querySelector('.progress');
const previous = document.getElementById('prev');
const next = document.getElementById('next');
const counter = document.getElementById('count');
const fullscreen = document.getElementById('full');
let current = 0;

function showSlide(index) {
    current = Math.max(0, Math.min(slides.length - 1, index));
    slides.forEach((slide, position) => {
        slide.hidden = position !== current;
    });
    previous.disabled = current === 0;
    next.disabled = current === slides.length - 1;
    counter.textContent = `${current + 1} / ${slides.length}`;
    progress.style.setProperty('--p', (current + 1) / slides.length);
    history.replaceState(null, '', `#${current + 1}`);
    window.scrollTo(0, 0);
}

function showFromHash() {
    const index = Number(location.hash.slice(1));
    showSlide(Number.isInteger(index) && index >= 1 && index <= slides.length ? index - 1 : 0);
}

function toggleFullscreen() {
    if (document.fullscreenElement) {
        document.exitFullscreen().catch(() => {});
    } else if (document.fullscreenEnabled) {
        document.documentElement.requestFullscreen().catch(() => {});
    }
}

previous.addEventListener('click', () => showSlide(current - 1));
next.addEventListener('click', () => showSlide(current + 1));
fullscreen.addEventListener('click', toggleFullscreen);
fullscreen.hidden = !document.fullscreenEnabled;
document.getElementById('full-sep').hidden = fullscreen.hidden;
window.addEventListener('hashchange', showFromHash);

document.addEventListener('keydown', event => {
    if (event.ctrlKey || event.metaKey || event.altKey) return;
    const target = event.target instanceof Element ? event.target : document.body;
    if (target.closest('.table-scroll') && ['ArrowLeft', 'ArrowRight'].includes(event.key)) return;
    if (event.key === ' ' && target.closest('a, button')) return;
    if (matchMedia('(max-width: 680px)').matches && ['PageUp', 'PageDown', ' '].includes(event.key)) return;
    switch (event.key) {
        case 'ArrowLeft':
        case 'PageUp':
            event.preventDefault();
            showSlide(current - 1);
            break;
        case 'ArrowRight':
        case 'PageDown':
        case ' ':
            event.preventDefault();
            showSlide(current + 1);
            break;
        case 'Home':
            event.preventDefault();
            showSlide(0);
            break;
        case 'End':
            event.preventDefault();
            showSlide(slides.length - 1);
            break;
        case 'f':
        case 'F':
            toggleFullscreen();
            break;
    }
});

showFromHash();
document.body.classList.add('presenting');
controls.hidden = false;
progress.hidden = false;
