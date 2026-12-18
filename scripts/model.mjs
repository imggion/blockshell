// Regenerate the original voxel model, its pixel textures and the data pack with node scripts/model.mjs.
import {mkdirSync, writeFileSync} from "node:fs"
import {dirname} from "node:path"
import {deflateSync} from "node:zlib"
const root = new URL("../src/main/resources/", import.meta.url)
function write(path, data) {
  const file = new URL(path, root)
  mkdirSync(dirname(file.pathname), {recursive:true})
  writeFileSync(file, data)
}
const asset = (file, data) => write("assets/t3craft/"+file+".json", JSON.stringify(data,null,2)+"\n")
const pack = (file, data) => write("data/t3craft/"+file+".json", JSON.stringify(data,null,2)+"\n")

function u32(n) { const b=Buffer.alloc(4); b.writeUInt32BE(n>>>0); return b }
function chunk(id,data) {
  const body=Buffer.concat([Buffer.from(id),data])
  let crc=-1
  for (const byte of body) {
    crc ^= byte
    for (let k=0;k<8;k++) crc=(crc>>>1)^((crc&1)?0xedb88320:0)
  }
  return Buffer.concat([u32(data.length),body,u32(~crc)])
}
const textures = {}
function tile(name,pixel) {
  const rgb=[]
  for(let y=0;y<32;y++){
    rgb.push(0)
    for(let x=0;x<32;x++){
      const c=pixel(x,y)
      rgb.push(c>>16,(c>>8)&255,c&255)
    }
  }
  const header=Buffer.concat([u32(32),u32(32),Buffer.from([8,2,0,0,0])])
  write("assets/t3craft/textures/block/"+name+".png", Buffer.concat([
    Buffer.from("89504e470d0a1a0a","hex"),chunk("IHDR",header),chunk("IDAT",deflateSync(Buffer.from(rgb))),chunk("IEND",Buffer.alloc(0))
  ]))
  textures[name]="t3craft:block/"+name
}
const speckle=(x,y)=>(x*37+y*41+(x*y*17))%7
tile("walnut",(x,y)=>y%8===7?0x613925:(y%8===0?0xc5854e:0xa46238)+speckle(x>>2,y)*0x040302)
tile("oak",(x,y)=>0x693724+speckle(x,y>>3)*0x050302)
tile("trim",(x,y)=>0x36394a+speckle(x>>2,y>>2)*0x010101)
tile("case",(x,y)=>0xb2b1a3+speckle(x>>2,y>>1)*0x030302)
tile("copper",(x,y)=>0xc77844+speckle(x>>2,y>>3)*0x050502)
tile("light",()=>0x74ffce)
tile("vent",(x,y)=>x>4 && x<28 && y>3 && y<28 && x%3===0 ?0x30313e:0x85867f)
tile("keyboard",(x,y)=>{
  if(y<2||y>29||x===0||x===31)return 0x9b9d98
  if(y>23&&x>6&&x<25)return 0xf0e3c9
  if(x%3===1||y%7<2)return 0x494754
  return (x>27&&y>9&&y<23)?0xe7844b:0xe1dfd1
})
tile("crt",(x,y)=>{
  if(x<1||x>30||y<2||y>29)return 0x0b1621
  if(y>=6&&y<16&&(x===4+Math.floor(Math.min(y-6,15-y)/2)||x===5+Math.floor(Math.min(y-6,15-y)/2)))return 0x70ffce
  if(y>=14&&y<=15&&x>=10&&x<=15)return 0x70ffce
  if(x>=4 && ((y===20&&x<21)||(y===23&&x<15)||(y===26&&x<24)))return x<10?0xe59a50:0x6bb2bc
  return y%2?0x173742:0x14303c
})
const elements=[]
function box(name,from,to,mat,overrides={},glow=false){
  const faces={}
  for(const side of ["north","south","west","east","up","down"]){
    faces[side]={uv:[0,0,16,16],texture:"#"+(overrides[side]??mat)}
  }
  elements.push({name,from,to,faces,...(glow?{shade:false,light_emission:12}:{})})
}
// North is the front. Everything stays within a single block.
box("drawers",[1,0,1],[6,7,15],"oak")
for(let i=0;i<2;i++){
  const h=0.5+i*3.25
  box("drawer "+i,[1.25,h,0.875],[5.75,h+2.75,1.125],"walnut")
  box("handle "+i,[2.5,h+1.25,0.5],[4.5,h+1.75,0.875],"copper")
}
for(const z of [1,13]){
  box("leg",[13,0,z],[15,7,z+2],"oak")
  box("boot",[12.875,0,z-0.125],[15.125,0.75,z+2.125],"trim")
}
box("crossbeam",[6,4,13],[13,6.75,14.5],"oak")
box("edge",[0,7,0],[16,7.625,16],"oak")
box("desk",[0,7.625,0],[16,9,16],"walnut")
box("stand",[5,9,9],[11,9.5,14],"trim")
box("stem",[6,9.5,10],[10,10.5,13],"case")
box("monitor",[2,10,9],[14,16,13],"case",{south:"vent",east:"vent",west:"vent"})
box("back",[3.5,10.5,13],[12.5,15.5,14.5],"trim",{south:"vent"})
box("bezel",[2.5,10.75,8.75],[13.5,15.625,9],"trim")
box("display",[2.875,11,8.6875],[13.125,15.375,8.75],"crt",{},true)
box("status",[2.625,10.25,8.925],[3.25,10.5,9],"light",{},true)
box("badge",[11,10.25,8.925],[13.25,10.5,9],"copper")
box("keyboard",[5,9,2],[14,9.5,5.75],"case",{up:"keyboard"})
box("mat",[1.5,9,1.5],[4.5,9.125,6],"trim")
box("mouse",[2.25,9.125,2.5],[3.75,9.75,4.875],"case")
box("wheel",[2.875,9.75,4],[3.125,9.875,4.625],"copper")
box("cord",[2.875,9.125,4.875],[3.125,9.25,8],"trim")
box("cord bend",[2.875,9.125,7.875],[7.125,9.25,8.125],"trim")
box("cord end",[6.875,9.125,8],[7.125,9.25,9],"trim")
asset("models/block/terminal",{parent:"minecraft:block/block",textures:{...textures,particle:"#walnut"},elements,
  display:{gui:{rotation:[29,45,0],translation:[0,0,0],scale:[0.64,0.64,0.64]}}})
asset("blockstates/terminal",{variants:Object.fromEntries(["north","east","south","west"].map((dir,i)=>["facing="+dir,{model:"t3craft:block/terminal",y:i*90}]))})
asset("items/terminal",{model:{type:"minecraft:model",model:"t3craft:block/terminal"}})
for(const lang of ["it_it","en_us"])asset("lang/"+lang,{"block.t3craft.terminal":"Terminal"})
pack("recipe/terminal",{type:"minecraft:crafting_shaped",key:{G:"minecraft:glass",R:"minecraft:redstone",P:"#minecraft:planks",I:"minecraft:iron_ingot"},pattern:[" G ","IRI","PPP"],result:{id:"t3craft:terminal"}})
pack("loot_table/blocks/terminal",{type:"minecraft:block",pools:[{rolls:1,condition:{type:"minecraft:survives_explosion"},entries:[{type:"minecraft:item",name:"t3craft:terminal"}]}]})
