"""Primitive geometriche condivise dagli script che generano i dati territoriali della Campania."""

from __future__ import annotations


def punto_in_anello(px: float, py: float, anello: list[tuple[float, float]]) -> bool:
    """Indica se il punto (px, py) cade dentro l'anello chiuso (ray casting)."""
    dentro = False
    for (x1, y1), (x2, y2) in zip(anello, anello[1:]):
        if (y1 > py) != (y2 > py):
            inter = (x2 - x1) * (py - y1) / (y2 - y1) + x1
            if px < inter:
                dentro = not dentro
    return dentro
