"""Square-grid circles, bores and boundary spans for lens models."""
from functools import lru_cache
from math import ceil, floor, isqrt


def half_width(radius, row, step):
    """Return the count of occupied cells on either side of the zero edge."""
    distance = floor((2*radius/step)**2+1e-9)-(2*row+1)**2
    return (isqrt(distance)+1)//2 if distance >= 0 else 0


def positions(radius, step):
    n = ceil(radius/step)
    return range(-n,n)


@lru_cache(maxsize=512)
def rows(radius, bore, step, west_flat=None, top_cut=None, exact=False):
    result = {}
    for j in positions(radius,step):
        outer = half_width(radius,j,step)
        if not outer:
            continue
        inner = half_width(bore,j,step)
        if bore and not exact:
            # Leave a full-cell wall even at the corners of each staircase.
            minimum = min(half_width(radius,k,step) for k in (j-1,j,j+1))
            inner = min(inner,max(0,minimum-1))
        left = -outer
        if west_flat and west_flat[0] <= (j+.5)*step < west_flat[1]:
            left = round(west_flat[2]/step)
        if top_cut and j >= round(top_cut[1]/step):
            inner = max(inner,round(top_cut[0]/step))
        spans = ((left,-inner),(inner,outer)) if inner else ((left,outer),)
        result[j] = tuple((a,b) for a,b in spans if a < b)
    return result


def contains(spans, midpoint):
    return any(a <= midpoint < b for a,b in spans)


def boundary(radius, bore, step, west_flat=None, top_cut=None, *, exact=False,
             front_rows=None, rear_rows=None, pixel_sides=False):
    profile = rows(radius,bore,step,west_flat,top_cut,exact)
    for j,spans in profile.items():
        below,above = profile.get(j-1,()),profile.get(j+1,())
        front = front_rows.get(j,()) if front_rows else ()
        rear = rear_rows.get(j,()) if rear_rows else ()
        for left,right in spans:
            cuts = {left,right}
            cuts.update(x for pair in below+above+front+rear for x in pair if left < x < right)
            for a,b in zip(sorted(cuts),sorted(cuts)[1:]):
                mid = (a+b)/2
                down,up = not contains(below,mid),not contains(above,mid)
                starts = range(a,b) if pixel_sides and (down or up) else (a,)
                for p in starts:
                    q = p+1 if pixel_sides and (down or up) else b
                    yield p*step,q*step,j*step,(j+1)*step, {
                        "north":not contains(front,mid),"south":not contains(rear,mid),
                        "west":p==left,"east":q==right,"down":down,"up":up,
                    }
