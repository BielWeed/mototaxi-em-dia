import json,sys,os
from PIL import ImageFont
FR="C:/Windows/Fonts/segoeui.ttf"; F={}
FAM="Roboto"
def fonte(t,b):
    k=(t,b)
    if k not in F: F[k]=ImageFont.truetype("C:/Windows/Fonts/"+("segoeuib.ttf" if b>=600 else "seguisb.ttf" if b==500 else "segoeui.ttf"),int(t*10))
    return F[k]
def larg(s,t,b,ls=0): return fonte(t,b).getlength(s)/10+ls*len(s)
def quebra(s,t,b,w,ls=0):
    out=[];cur=""
    for p in s.split(" "):
        n=(cur+" "+p).strip()
        if larg(n,t,b,ls)<=w or not cur: cur=n
        else: out.append(cur);cur=p
    return out+[cur]
def cor(h):
    h=h.lstrip("#"); return dict(r=int(h[0:2],16)/255,g=int(h[2:4],16)/255,b=int(h[4:6],16)/255,a=1)
I=[10]
def nid(): I[0]+=1; return f"1:{I[0]}"
TX,CZ,VD,VC,BD,CT,FU,ER="#17181A","#5F6166","#FFC629","#FFF3CC","#E6E3DB","#8B8A85","#F8F6F0","#B3261E"
class Tela:
    def __init__(s,nome,x,letra=1.0,h=780): s.n=[];s.x0=x;s.nome=nome;s.y=0;s.k=letra;s.h=h;s.fim=h
    def ret(s,x,y,w,h,c=None,b=None,r=0,bw=1):
        s.n.append(dict(id=nid(),name="caixa",type="RECTANGLE",absoluteBoundingBox=dict(x=s.x0+x,y=y,width=w,height=h),fills=[dict(type="SOLID",color=cor(c))] if c else [],strokes=[dict(type="SOLID",color=cor(b))] if b else [],strokeWeight=bw,strokeAlign="INSIDE",cornerRadius=r))
    def txt(s,x,y,t,tam=16,peso=400,c=TX,w=None,al="LEFT",ls=0):
        tam=tam*s.k; lh=round(tam*1.38); w=w or 312; li=quebra(t,tam,peso,w,ls)
        for i,l in enumerate(li):
            s.n.append(dict(id=nid(),name=l[:30],type="TEXT",characters=l,absoluteBoundingBox=dict(x=s.x0+x,y=y+i*lh,width=w,height=lh),fills=[dict(type="SOLID",color=cor(c))],strokes=[],style=dict(fontFamily=FAM,fontWeight=peso,fontSize=tam,lineHeightPx=lh,letterSpacing=ls,textAlignHorizontal=al,textAlignVertical="CENTER",textAutoResize="NONE")))
        return len(li)*lh
    def linha(s,x1,y1,x2,y2,c=TX,p=2):
        s.n.append(dict(id=nid(),name="traço",type="VECTOR",absoluteBoundingBox=dict(x=s.x0+min(x1,x2),y=min(y1,y2),width=abs(x2-x1),height=abs(y2-y1)),fills=[],strokes=[dict(type="SOLID",color=cor(c))],strokeWeight=p,strokeCap="ROUND",strokeGeometry=[],fillGeometry=[],size=dict(x=abs(x2-x1),y=abs(y2-y1)),vectorPaths=[dict(windingRule="NONE",data=f"M{x1-min(x1,x2)} {y1-min(y1,y2)} L{x2-min(x1,x2)} {y2-min(y1,y2)}")]))
    def seta(s,x,y,c=CZ): s.txt(x-4,y-13,"›",22,400,c,14,"CENTER")
    def topo(s,t,volta=True):
        s.ret(0,0,360,24,"#EDEAE1")
        if volta: s.txt(18,38,"←",22,500,TX,24); s.y=36+max(30,s.txt(60,38,t,20,700,TX,276))+14
        else: s.y=40+s.txt(24,40,t,28,700)+10
    def rot(s,t): s.y+=10; s.y+=s.txt(24,s.y,t,12,500,CZ,ls=1.2)+8
    def campo(s,r,v,ajuda=None,dica=False,alto=0):
        h=round(56*max(1,s.k*.95))+alto; s.ret(24,s.y,312,h,"#FFFFFF",CT,12); s.txt(38,s.y+6,r,12,500,CZ,284); s.txt(38,s.y+6+round(17*s.k),v,16,400,"#8E877D" if dica else TX,284); s.y+=h+4
        if ajuda: s.y+=s.txt(38,s.y,ajuda,12,400,CZ,284)
        s.y+=8
    def grupo(s,ls):
        y=s.y; i=len(s.n)
        for j,l in enumerate(ls):
            n,v,t=(l+("seta",))[:3]; w=230 if t!="seta" else 262; yy=s.y+11
            h=s.txt(40,yy,n,16,500,ER if t=="perigo" else TX,w)
            if v: h+=s.txt(40,yy+h,v,13,400,ER if v.startswith("Acabou") else CZ,w)
            H=max(52,h+22); m=s.y+H/2
            if t=="seta": s.seta(318,m)
            if t in("lig","des"): s.ret(276,m-14,48,28,"#2E8B57" if t=="lig" else "#D9D3C9",None,14); s.ret(300 if t=="lig" else 280,m-10,20,20,"#FFFFFF",None,10)
            s.y+=H
            if j<len(ls)-1: s.ret(24,s.y,312,1,BD); s.y+=1
        c=dict(id=nid(),name="cartão",type="RECTANGLE",absoluteBoundingBox=dict(x=s.x0+24,y=y,width=312,height=s.y-y),fills=[dict(type="SOLID",color=cor("#FFFFFF"))],strokes=[dict(type="SOLID",color=cor(BD))],strokeWeight=1,strokeAlign="INSIDE",cornerRadius=16)
        s.n.insert(i,c); s.y+=10
    def mais(s,t): s.txt(24,s.y+4,t,15,500,VD); s.y+=34*s.k
    def botao(s,t,abas=False,extra=None):
        b=s.h-(64 if abas else 0); s.cheia=getattr(s,"cheia",False); s.ret(0,b-76,360,76,FU); s.ret(24,b-66,312,52,VD,None,16); s.txt(24,b-51,t,16,700,TX,312,"CENTER"); s.fim=b-76
        if abas:
            s.ret(0,b,360,64,"#FFFFFF",BD)
            for i,a in enumerate(ABAS): s.txt(i*90,b+22,a,12,700 if i==1 else 400,VD if i==1 else CZ,90,"CENTER")
    def no(s): return dict(id=nid(),name=s.nome,type="FRAME",clipsContent=True,absoluteBoundingBox=dict(x=s.x0,y=0,width=360,height=s.h),fills=[dict(type="SOLID",color=cor(FU))],strokes=[],cornerRadius=0,children=s.n)
ABAS=["Hoje","Agenda","Clientes","Lava-jato"]
