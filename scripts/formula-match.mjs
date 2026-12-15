// Offline comparison baseline. Can only retrieve complete formulas seen in train.
import {readFileSync,writeFileSync} from "node:fs";
import {audit} from "./formula-data.mjs";

function raster(strokes) {
    let l=Infinity, r=-Infinity, t=Infinity, b=-Infinity;
    for (const stroke of strokes) for (const {x,y} of stroke.points) {
        l=Math.min(l,x); r=Math.max(r,x); t=Math.min(t,y); b=Math.max(b,y);
    }
    const scale=Math.min(120/(r-l||1),56/(b-t||1));
    const image=new Uint8Array(128*64);
    let count=0;
    for (const {points} of strokes) {
        let last;
        for (const p of points) {
            const x=64+(p.x-l-(r-l)/2)*scale, y=32+(p.y-t-(b-t)/2)*scale;
            last ??= {x,y};
            const dx=x-last.x, dy=y-last.y;
            const steps=Math.max(1,Math.ceil(Math.hypot(dx,dy)*2));
            for (let k=0;k<=steps;k++) {
                const center=Math.round(last.y+dy*k/steps)*128+Math.round(last.x+dx*k/steps);
                for (const offset of [-128,-1,0,1,128]) {
                    if (!image[center+offset]) count++;
                    image[center+offset]=1;
                }
            }
            last={x,y};
        }
    }
    if (!count) throw Error("Нет штрихов");
    return {image,count};
}

export function match(train,queries) {
    if (!train.length || !queries.length) throw Error("Пустая выборка");
    const boards=new Set(train.map(r=>r.boardId)), ids=new Set(train.map(r=>r.sampleId));
    const templates=train.map(row=>{
        if (row.reviewed!==true || !row.latex?.trim()) throw Error("Непроверенный шаблон");
        return {...raster(row.strokes),latex:row.latex};
    });
    return queries.map(({sampleId,boardId,strokes})=>{
        if (boards.has(boardId) || ids.has(sampleId)) throw Error("Пересечение выборок");
        const start=performance.now();
        const {image,count}=raster(strokes);
        const pixels=[];
        for (let i=0;i<image.length;i++) if (image[i]) pixels.push(i);
        let similarity=-1, latex="";
        for (const template of templates) {
            let overlap=0;
            for (const i of pixels) overlap+=template.image[i];
            const dice=2*overlap/(count+template.count);
            if (dice>similarity) { similarity=dice; latex=template.latex; }
        }
        return {sampleId,latex,similarity,inferenceMs:performance.now()-start};
    });
}

if (import.meta.main) {
    const [train,dev,out]=process.argv.slice(2);
    if (!out) throw Error("node scripts/formula-match.mjs train.jsonl dev.jsonl answers.jsonl");
    const read=file=>readFileSync(file,"utf8").split(/\r?\n/).filter(s=>s.trim());
    const a=read(train), b=read(dev);
    const {ready,errors}=audit([...a,...b]);
    if (errors.length || ready.length!==a.length+b.length) throw Error("Проверьте повторы и разметку выборок");
    const parse=s=>JSON.parse(s,(k,v,c)=>k==="boardId" ? c.source : v);
    const results=match(a.map(parse),b.map(parse));
    writeFileSync(out,results.map(r=>JSON.stringify(r)+"\n").join(""),{flag:"wx"});
}
