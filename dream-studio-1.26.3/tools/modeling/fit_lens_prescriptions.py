"""Fit paraxial prescriptions to digitized cross-sections and public focal marks.

The drawings give element order and shape priors. Glass grades, surface
curvatures and group travel are fitted approximations. Requires NumPy/SciPy
only when regenerating the Java table.
"""

from ast import literal_eval
from dataclasses import dataclass, replace
from pathlib import Path
import re

import numpy as np
from scipy.optimize import least_squares


HERE = Path(__file__).resolve().parent
TARGET = HERE.parents[1]/"src/main/java/dev/physicalcamera/LensPrescriptions.java"
WAVELENGTHS = np.array([.610, .550, .460])
MATERIALS = {
    "AIR": (1, 0),
    "CROWN": (1.5168, 64.2),
    "FLINT": (1.620, 36.4),
    "ASPHERICAL": (1.590, 58),
    "ED": (1.497, 81.5),
    "ASPHERICAL_ED": (1.497, 81.5),
    "SUPER_ED": (1.438, 94.9),
    "FLUORITE": (1.4338, 95.2),
    "SR": (1.635, 40),
}
MATERIAL_ALIASES = {"standard": "CROWN", "w": "CROWN", "r": "SUPER_ED", "y": "ED"}


def index(name):
    nd, abbe = MATERIALS[name]
    if abbe == 0:
        return np.ones(3)
    coefficient = (nd-1)/abbe/(1/.48613**2-1/.65627**2)
    return nd+coefficient*(1/WAVELENGTHS**2-1/.58756**2)


def chart(filename, variable="GLASS"):
    text=(HERE/filename).read_text(encoding="utf-8")
    match=re.search(rf"^{variable}\s*=\s*(\(.*?^\))",text,re.M|re.S)
    return literal_eval(match[1])


@dataclass(frozen=True)
class Element:
    material: str
    thickness: float
    air_gap: float
    front_prior: float
    back_prior: float
    radius: float
    name: str


def elements(rows, groups, axial_scale, radial_scale, label):
    # The closest matching front/rear boundaries indicate cemented joints.
    # Use the published group count to resolve a one-pixel ambiguity in the drawing.
    candidates = []
    for i,(a,b) in enumerate(zip(rows,rows[1:])):
        cost=abs(a[4]-b[2])+.37*abs(a[3]-b[1])+.17*abs(a[0]-b[0])
        candidates.append((cost,i))
    joints={i for _,i in sorted(candidates)[:len(rows)-groups]}

    def curvature(edge,centre,radius):
        sag=(edge-centre)*axial_scale
        return 2*sag/(radius**2+sag**2)

    parts=[]
    for i,(height,front_edge,front_centre,back_edge,back_centre,glass) in enumerate(rows):
        radius=height*radial_scale
        thickness=max(.30,(back_centre-front_centre)*axial_scale)
        air_gap=0.0
        if i+1<len(rows) and i not in joints:
            air_gap=max(.30,(rows[i+1][2]-back_centre)*axial_scale)
        front=curvature(front_edge,front_centre,radius)
        back=curvature(back_edge,back_centre,radius)
        material=MATERIAL_ALIASES.get(glass,glass.upper())
        # A generic white region identifies no glass grade. Keep distinct
        # media on a white-to-white cemented interface.
        if i>0 and i-1 in joints and material=="CROWN" and parts[-1].material=="CROWN":
            material="FLINT"
        parts.append(Element(material,thickness,air_gap,front,back,radius,f"{label}{i}"))
    return parts


def surfaces(parts):
    surface=[]
    incoming="AIR"
    for i,part in enumerate(parts):
        after=part.material
        previous=parts[i-1] if incoming!="AIR" else None
        prior=part.front_prior if previous is None else (previous.back_prior+part.front_prior)/2
        r=part.radius if previous is None else min(part.radius,previous.radius)
        surface.append((f"{part.name} entry",index(after)-index(incoming),
                        index(after),part.thickness,prior,r,None))
        if part.air_gap>0 or i==len(parts)-1:
            surface.append((f"{part.name} exit",index("AIR")-index(after),
                            index("AIR"),part.air_gap,part.back_prior,part.radius,i))
            incoming="AIR"
        else:
            incoming=after
    return surface


def fit(parts, focal, back_focus, *, movers=0, previous=None):
    surface=surfaces(parts)
    count=len(surface)
    states=len(focal)
    dk=.04
    dt=25
    focal=np.asarray(focal)
    names=[s[0] for s in surface]
    delta=np.stack([s[1] for s in surface],axis=0)
    index_after=np.stack([s[2] for s in surface],axis=0)
    distance=np.array([s[3] for s in surface])
    radius=np.array([s[5] for s in surface])
    prior=np.array([s[4] for s in surface])
    fixed=previous or {}
    adjustable=[i for i,name in enumerate(names) if name not in fixed]
    for i,name in enumerate(names):
        if name in fixed:
            prior[i]=fixed[name]
    air_positions=sorted(i for i in range(count) if surface[i][6] is not None and .3<=distance[i] and i<count-1)
    moving=sorted(sorted(air_positions,key=lambda i:distance[i],reverse=True)[:movers])
    travel0=np.tile(distance[moving],(states,1))
    limit=np.minimum(.18,1.52/radius)
    # Preserve strongly identified surface signs from the diagram. Weak sag
    # in the raster can lie on either side of flat after fitting.
    ratios=np.full_like(prior,.30)
    ratios[0]=.68
    min_k=np.where(prior>.003,prior*ratios,-limit)
    max_k=np.where(prior<-.003,prior*ratios,limit)
    initial=np.clip(prior,min_k,max_k)
    fit_count=len(adjustable)
    focus_weight=7*np.maximum(1,focal/50)
    if not fit_count:
        raise ValueError("At least one surface must be fitted")

    def evaluate(x, with_jac):
        k=prior.copy()
        k[adjustable]=x[:fit_count]*dk
        thickness=np.tile(distance,(states,1))
        thickness[:,moving]=x[fit_count:].reshape(states,-1)*dt
        power=delta*k[:,None]
        t=thickness[:,:,None]/index_after
        power=power[None]
        matrices=np.zeros((states,count,3,2,2))
        matrices[:,:,:,0,0]=1-t*power
        matrices[:,:,:,0,1]=t
        matrices[:,:,:,1,0]=-power
        matrices[:,:,:,1,1]=1
        prefix=np.empty((states,count+1,3,2,2))
        prefix[:,0]=np.eye(2)
        for i in range(count):
            prefix[:,i+1]=matrices[:,i]@prefix[:,i]
        matrix=prefix[:,-1]
        if not with_jac:
            return k, thickness, matrix
        suffix=np.empty_like(prefix)
        suffix[:,-1]=np.eye(2)
        for i in range(count-1,-1,-1):
            suffix[:,i]=suffix[:,i+1]@matrices[:,i]
        deriv_k=np.zeros_like(matrices)
        deriv_k[:,:,:,0,0]=-t*delta
        deriv_k[:,:,:,1,0]=-delta
        variation=(suffix[:,1:]@deriv_k@prefix[:,:-1])[:,adjustable]*dk
        deriv=np.zeros((states,len(x),3,2,2))
        deriv[:,:fit_count]=variation
        deriv_t=np.zeros_like(matrices)
        deriv_t[:,:,:,0,0]=-power/index_after
        deriv_t[:,:,:,0,1]=1/index_after
        change=(suffix[:,1:]@deriv_t@prefix[:,:-1])[:,moving]*dt
        for j in range(states):
            start=fit_count+j*len(moving)
            deriv[j,start:start+len(moving)]=change[j]
        return k,thickness,matrix,deriv

    def metrics(green_a,green_c,a,c,d):
        z=back_focus
        f=focal.reshape((states,)+(1,)*(green_c.ndim-1))
        relative=f[...,None]
        return np.concatenate([
            (green_c*f*42).ravel(),
            ((green_a+z*green_c)*focus_weight).ravel(),
            ((c-green_c[...,None])*relative*17).ravel(),
            (((a+z*c)-(green_a+z*green_c)[...,None])*2.2).ravel(),
            ((d[...,1]-1)*.11).ravel(),
        ])

    metric_offset=np.r_[np.full(states,42.),np.zeros(2*states*3+2*states)]

    def loss(x):
        _,_,matrix=evaluate(x,False)
        a,c,d=matrix[...,0,0],matrix[...,1,0],matrix[...,1,1]
        travel=(x[fit_count:].reshape(states,-1)-travel0/dt)
        return np.r_[
            metrics(a[:,1],c[:,1],a,c,d)+metric_offset,
            (x[:fit_count]-prior[adjustable]/dk)*.24,
            travel.ravel()*.21,
            np.diff(travel,n=2,axis=0).ravel()*.44,
        ]

    # Explicit Jacobian of the ordered matrix product and the linear priors.
    def jacobian(x):
        _,_,_,deriv=evaluate(x,True)
        n=len(x)
        # Transpose so flattening each metric leaves the fitting columns last.
        a=np.swapaxes(deriv[...,0,0],1,2)
        c=np.swapaxes(deriv[...,1,0],1,2)
        d=np.swapaxes(deriv[...,1,1],1,2)
        A,C=a[:,1],c[:,1]
        res=[
            C*focal[:,None]*42,
            (A+back_focus*C)*focus_weight[:,None],
            ((c-C[:,None,:])*focal[:,None,None]*17).reshape(-1,n),
            ((a+back_focus*c-(A+back_focus*C)[:,None,:])*2.2).reshape(-1,n),
            d[:,1]*.11,
        ]
        eye=np.eye(n)
        smooth=np.diff(eye[fit_count:].reshape(states,len(moving),n),n=2,axis=0)
        return np.concatenate([*res,eye[:fit_count]*.24,eye[fit_count:]*.21,smooth.reshape(-1,n)*.44])

    x0=np.r_[initial[adjustable]/dk,travel0.ravel()/dt]
    lower=np.r_[min_k[adjustable]/dk,np.maximum(.24,travel0.ravel()*.17)/dt]
    upper=np.r_[max_k[adjustable]/dk,np.tile(np.maximum(14,travel0[0]*2.35+14),states)/dt]
    result=least_squares(loss,x0,bounds=(lower,upper),jac=jacobian,max_nfev=950,ftol=2e-9)
    k,travel,m=evaluate(result.x,False)
    measured=-1/m[:,1,1,0]
    back=-m[:,1,0,0]/m[:,1,1,0]
    assert np.max(np.abs(measured/focal-1))<.022,(focal,measured)
    assert np.all((back>4)&(back<65)),(focal,back)
    assert np.max(np.abs(np.linalg.det(m)-1))<1e-10
    print(f"{focal}: fitted EFL {measured.round(3)} mm, back focus {back.round(2)} mm",flush=True)
    return dict(zip(names,k)),travel[:,moving],{surface[i][6]: j for j,i in enumerate(moving)}


def description(name,parts,marked,focal,back_focus,*,movers=0,previous=None):
    fitted,travel,moving=fit(parts,focal,back_focus,movers=movers,previous=previous)
    lines=[]
    for i,part in enumerate(parts):
        entry=fitted[f"{part.name} entry"]
        exit=fitted.get(f"{part.name} exit",0)
        moving_gap=moving.get(i,-1)
        lines.append(f"            new Element(Glass.{part.material},{part.thickness:.6f},{entry:.10f},"
                     f"{exit:.10f},{part.air_gap:.6f},{moving_gap})")
    joined=",\n".join(lines)
    labels=",".join(str(x) for x in marked)
    gaps=",".join("{"+",".join(f"{v:.7f}" for v in group)+"}" for group in travel)
    result=f"""    static final Z24120Optics.Prescription {name} = new Z24120Optics.Prescription(
        new double[]{{{labels}}}, new Element[]{{
{joined}
        }}, new double[][]{{{gaps}}});
"""
    return result,fitted


def main():
    profiles=[]
    configurations=[
        ("ULTRAWIDE","make_z14_24.py","GLASS",11,.228,.280,[14,18,21,24],[14,18,21,24],23,4),
        ("LONG_ZOOM","make_z100_400.py","GLASS",20,.350,.450,[100,135,200,300,400],[100,135,200,300,400],23,5),
        ("NOCT","make_z58_noct.py","GLASS",10,.245,.360,[58],[58],22,0),
        ("XCD","make_x2d_ii.py","XCD_GLASS",13,.114,.143,[35,45,60,100],[36,45.384615,59.461538,97],26,5),
    ]
    for name,file,var,groups,sx,sy,marked,focal,back,movers in configurations:
        parts=elements(chart(file,var),groups,sx,sy,"base")
        table,_=description(name,parts,marked,focal,back,movers=movers)
        profiles.append(table)
    tele_file="make_z600_tc.py"
    tele=elements(chart(tele_file),16,.760,.765,"tele")
    table,prior=description("SUPERTELE",tele,[600],[600],28)
    profiles.append(table)
    converter=elements(chart(tele_file,"CONVERTER"),4,.760,.765,"tc")
    # The TC module occupies part of the original gap between the 14th and
    # 15th elements. Retain the native prescription on either side of it.
    insertion=14
    combined=tele[:insertion]+converter+tele[insertion:]
    combined[insertion-1]=replace(combined[insertion-1],air_gap=(542-534)*.760)
    end=insertion+len(converter)-1
    combined[end]=replace(combined[end],air_gap=(593-586)*.760)
    table,_=description("SUPERTELE_TC",combined,[840],[840],28,movers=4,previous=prior)
    profiles.append(table)
    contents=(
        "package dev.physicalcamera;\n\n"
        "import dev.physicalcamera.Z24120Optics.Element;\n"
        "import dev.physicalcamera.Z24120Optics.Glass;\n\n"
        "/** Reference-derived fits generated by tools/modeling/fit_lens_prescriptions.py. */\n"
        "final class LensPrescriptions {\n"+"\n".join(profiles)
        +"\n    private LensPrescriptions() {}\n}\n"
    )
    TARGET.write_text(contents,encoding="utf-8")


if __name__=="__main__":
    main()
