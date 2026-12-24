// Original layered artwork for Wavelet. Run from the repository root with Node and @resvg/resvg-js 2.6.2.
// The rendered PNGs live in drawable-nodpi. No Node tooling is needed to build the APK.
const { Resvg } = require('@resvg/resvg-js')
const fs = require('node:fs')
let seed = 13415
const rnd = () => (seed = Math.imul(1664525, seed) + 1013904223 >>> 0) / 4294967296
const int = (a,b) => Math.round(a + (b-a)*rnd())
const pick = arr => arr[int(0,arr.length-1)]
let art = ''
function save(name, w=1200, h=1100) {
  const svg = '<svg xmlns="http://www.w3.org/2000/svg" width="'+w+'" height="'+h+'" viewBox="0 0 '+w+' '+h+'">'+art+'</svg>'
  fs.writeFileSync('app/src/main/res/drawable-nodpi/'+name+'.png', new Resvg(svg).render().asPng())
  art=''
}
function gradient(id,colors,radial=false) {
  const tag = radial ? 'radialGradient':'linearGradient'
  art += '<defs><'+tag+' id="'+id+'" '+(radial?'':'x2="0" y2="1"')+'>'+
    colors.map(([offset,color,o=1])=>'<stop offset="'+offset+'" stop-color="#'+color+'" stop-opacity="'+o+'"/>').join('')+
    '</'+tag+'></defs>'
}
const ink = c=> c.startsWith('$') ? 'url(#'+c.slice(1)+')' : '#'+c
function rect(x,y,w,h,c,r=0,a=1) {
  art += '<rect fill="'+ink(c)+'" x="'+x+'" y="'+y+'" width="'+w+'" height="'+h+'" rx="'+r+'" opacity="'+a+'"/>'
}
function path(d,c,a=1,sw) {
  art += '<path d="'+d+'" opacity="'+a+'" '+(sw?'fill="none" stroke="'+ink(c)+'" stroke-width="'+sw+'" stroke-linecap="round" stroke-linejoin="round"':'fill="'+ink(c)+'"')+'/>'
}
function ellipse(x,y,r,h,c,o=1) {
  art += '<ellipse cx="'+x+'" cy="'+y+'" rx="'+r+'" ry="'+h+'" fill="'+ink(c)+'" opacity="'+o+'"/>'
}
const circle = (x,y,r,c,a)=>ellipse(x,y,r,r,c,a)
const glow = (id,c) =>gradient(id,[[0,c,1],[.22,c,.43],[.55,c,.14],[1,c,0]],true)
glow('gold','ffbb75')
glow('star','fffad9')
glow('pink','ff5fac')
gradient('sky',[[0,'141436'],[.21,'422d86'],[.41,'9954c6'],[.53,'f478a2'],[.61,'ffaf84'],[.7,'ffe0a6'],[1,'c2548d']])
rect(0,0,1200,1100,'$sky')
ellipse(560,697,570,260,'$gold',.9)
for(let i=0;i<295;i++){
  const x=int(0,1200), y=int(0,576), r=0.4+Math.pow(rnd(),3)*2.5
  circle(x,y,r,'fff3fe',.28+rnd()*.65)
  if (r>2.2) circle(x,y,16,'$star',.53)
}
for (const [x,y,s] of [[1004,145,8],[489,213,6],[668,134,11],[320,398,9],[960,317,10],[68,286,6],[520,432,6],[393,318,4]]){
  circle(x,y,3*s,'$star',.55)
  path('M'+x+' '+(y-s*1.6)+'q0 '+s*1.6+' '+s+' '+s*1.6+'q-'+s+' 0 -'+s+' '+1.6*s+'q0 -'+1.6*s+' -'+s+' -'+1.6*s+'q'+s+' 0 '+s+' -'+1.6*s,'fff9da')
}
circle(716,284,246,'$star',.42)
circle(716,284,140,'$gold',.35)
path('M709 202 A85 85 0 1 0 796 317 A78 78 0 0 1 709 202','fff3bc')
path('M709 202 A85 85 0 0 0 741 369 A91 91 0 0 1 709 202','ffffff',.54)
// Wind-swept clouds. Feather the highlights into thin bands along the horizon.
for(const [x,y,w,h,col] of [[214,305,455,44,'ca86ed'],[1001,395,605,63,'f598d3'],[35,463,672,55,'ffb0ca'],[465,523,266,12,'ffbccd'],[693,471,421,14,'ffd095'],[718,598,603,27,'ffcb9c']]){
  for(let i=0;i<25;i++){
    const u=rnd()-.5, cx=x+u*w, cy=y-(1-u*u*4)*rnd()*h
    ellipse(cx,cy,9+rnd()*.24*w,1.3+rnd()*.12*h,col,.05+rnd()*.17)
    if(i%4==0)rect(cx,cy+4,int(36,149),int(1,3),'ffdcab',2,.59)
  }
}
path('M0 548L77 512 125 555 149 536 206 578 267 554 329 592 383 573 527 645 615 631 735 554 762 579 880 528 949 582 1005 524 1043 558 1122 505 1200 530V751H0Z','743a98',.44)
path('M0 555L181 612 276 598 372 644 508 659 640 658 820 606 920 610 1110 563 1200 594V741H0Z','914882',.75)
const lights = ['ffcf86','ffdca6','feb5bb','ffb0bb','b7cfff','cc90ff','fdefbc']
function block(x,y,w,h,c,tier) {
  const side=Math.round(w*.27), l=x+side
  rect(x,y,w,h,c)
  rect(x,y,side,h,'b598fe',0,.17)
  rect(l,y,w-side,3,'ff9c99',0,.37)
  if (rnd()>.3) rect(x+w*.2,y-int(3,14),w*.55,16,c)
  if (tier===1 && rnd()>.56){
    const hy=y-int(18,73)
    rect(l,hy,2,y-hy,c)
    circle(l,hy,12,'$pink')
    circle(l,hy,2.2,'ffceaf')
  }
  let windows= int(4,9), ww=w/windows, wh=tier===0?8:12
  for(let row=0; row<h/wh-1;row++){
    const yy = y+wh/2+row*wh
    for(let i=0;i<windows;i++){
      if (rnd()>.44)continue
      const xx = x+2+i*ww
      rect(xx,yy,ww*.56,wh*.43,pick(lights),.6,.24+.73*rnd())
    }
  }
}
for(let x=-10;x<1200;){
  const w=int(18,53), h=30+int(0,55)+Math.round(Math.abs(x-544)*.13)
  block(x,732-h,w,h,'8c519d',0)
  x+=w-2
}
gradient('tower',[[0,'301d63'],[1,'7048b0']])
for(let x=-38;x<1200;){
  const w=int(34,85),h=int(51,97)+Math.round(Math.abs(x-580)*rnd()*.46)
  block(x,736-h,w,h,'$tower',1)
  x+=w-2
}
block(348,466,67,269,'433079',1)
block(357,444,47,22,'302060',0)
rect(378,363,4,87,'352764')
rect(375,409,10,37,'352764')
rect(364,438,31,9,'392464')
rect(366,438,27,3,'ffacf6')
circle(380,361,24,'$pink')
circle(380,361,3.8,'ffeeab')
for (let x=0;x<1200;){
  const w=int(47,113),h=int(18,50)+Math.round(Math.abs(x-576)*rnd()*.31)
  block(x,740-h,w,h,'241946',1)
  x+=w-3
}
for (let x=0;x<1200;x+=16) {
  circle(x,730,11,'$gold',.7)
  circle(x,730,2,pick(lights))
}
gradient('river',[[0,'a95b9a'],[.17,'523879'],[.64,'202043'],[1,'0e1020']])
rect(0,735,1200,365,'$river')
for(let i=0;i<75;i++){
  const x=int(0,1200)
  ellipse(x,787,int(2,21),int(67,140),pick(['$gold','$pink','291b55']),.09+rnd()*.31)
}
for(let i=0;i<1510;i++){
  const x=int(0,1200), y=int(735,1025)
  rect(x,y,int(4,52),int(1,4),pick(y<870?lights.concat(['1a1539','342759']):['a661ae','eca1c3','120e33','6151af']),1,rnd()*(1050-y)/450)
}
// Rail deck, beams, supports and overhead catenary.
const iron='100f27'
for(let x=-45;x<1220;x+=265){
  rect(x,840,48,244,iron)
  rect(x+7,840,13,210,'473355',0,.52)
  path('M'+(x-37)+' 846h120l-40 45h-42Z',iron)
  rect(x+18,676,6,150,iron)
  rect(x-3,691,56,4,iron)
  for(const [dy,sag] of [[681,32],[703,5]])path('M'+(x+20)+' '+dy+'q130 '+sag+' 265 0',iron,.87,2.3)
}
rect(0,810,1200,43,iron)
rect(0,820,1200,3,'473767')
rect(0,832,1200,2,'3f3658')
for(let i=0;i<1200;i+=30)rect(i,834,4,16,'2d2546')
save('skyline')
// A four-car night train, drawn in its own transparent layer.
glow('gold','ffcb77')
gradient('car',[[0,'755a8d'],[.11,'3d3261'],[.68,'1a1835'],[1,'282049']])
gradient('glass',[[0,'fff5b0'],[1,'ef845d']])
for(let i=0;i<4;i++){
  const x = 12+i*235
  rect(x-8,43,241,26,'0a0c1a')
  rect(x+7,10,218,11,'241934',4)
  rect(x,16,230,51,'$car',8)
  rect(x,16,224,3,'ffb6a2',2)
  rect(x,50,229,4,'fb7e85')
  rect(x+15,6,32,8,'342444')
  for(let j=0;j<10;j++){
    const dx=x+9+j*21
    if(j==1||j==8) rect(dx-1,24,17,40,'150d25',2)
    rect(dx,26,15,17,'$glass',2,rnd()>.15?1:.45)
    if(rnd()>.49) circle(dx+8,42,5,'542c46')
  }
  for(let j=0;j<4;j++)circle(x+14+j*62,38,53,'$gold',.17)
}
circle(943,52,47,'$gold')
circle(943,52,5,'fffac2')
save('midnight_express',1000,70)
// Foreground. The roof and a little listener are separate from the moving train.
const black='0c0b1c', purple='2b2149'
gradient('roof',[[0,'22203b'],[1,'090a13']])
gradient('fur',[[0,'2b2049'],[.66,'100f24'],[1,'0e0e1c']])
gradient('earcup',[[0,'8163d4'],[.46,'3b3074'],[1,'282249']])
glow('mint','aaff89')
glow('lamp','ff9962')
for (const [x,y,sw] of [[85,402,17],[215,671,9]]) {
  rect(x,y,sw,620,black)
  rect(x+sw-2,y,2,520,'715189')
  for(const s of [33,78]){
    rect(x-56,y+s,128,9,black)
    for (let k=0;k<4;k++)rect(x-43+32*k,y+s-10,7,16,black)
  }
  path('M'+(x+2)+' '+(y+80)+'l38 -49',black,1,6)
  path('M'+(x+2)+' '+(y+80)+'l-38 -49',black,1,6)
}
for (const i of [0,1,2,3]) {
  const x=42+i*32, y=427+i*4
  path('M-28 '+(y-80)+' Q5 '+y+' '+x+' '+y+' Q129 '+(y+85)+' '+(175+i*32)+' '+(696+i*4)+' Q405 '+(920+i*8)+' 743 '+(778+i*7),black,1,i===0?4:2)
}
path('M-20 819L135 833 203 916 430 940 706 953 701 1130H0Z',black)
path('M1200 42Q1113 346 795 702 M1220 139Q1122 390 781 725',black,.8,4)
rect(1129,266,16,724,black)
rect(1130,270,2,588,'a76a8c')
rect(1082,291,118,12,black)
rect(1106,275,9,20,black)
rect(1155,275,9,20,black)
for(let i=0;i<52;i++){
  const x=int(0,1200), y=x<590?int(929,957):int(974,1005)
  if(x>620 && x<1100) continue
  path('M'+x+' '+y+'q-7 -26 '+int(-50,30)+' -'+int(31,83)+' l18 97',black)
}
rect(547,950,653,150,'$roof')
rect(547,951,653,5,'9a7498')
rect(567,966,642,6,black)
rect(101,962,1100,140,'0b0b17',6,.8)
for(let x=612;x<1200;x+=132)rect(x,974,6,66,'2a2441')
ellipse(884,954,198,13,'020510',.8)
path('M917 911 C1103 989 1012 835 1112 818','0d0a1a',1,41)
path('M955 907 C1063 952 1020 804 1112 799','8c598a',1,4)
path('M797 928Q776 867 842 790L934 766Q992 787 1015 885Q1040 961 951 953L782 953Q776 933 797 928Z','$fur')
path('M995 831Q1040 901 1007 934 M799 924Q791 883 836 820','5c457f',1,4)
path('M781 951Q783 921 819 929L836 873 M864 950L866 870 M884 951Q881 930 913 929Q914 874 960 868','070713',1,7)
// Ears, fur, over-ear headphones and neon trim.
path('M743 699C729 643 744 578 763 563L842 621 Q872 608 924 617L995 552Q1027 571 1018 709 Q1046 832 877 841 Q705 834 743 699Z','120e20')
path('M745 698Q731 619 762 562L839 617 M923 615L997 551Q1021 583 1017 675','bb7fbc',1,6)
path('M757 663Q751 615 766 590L815 632 M945 628L991 582Q1007 616 996 646','653b6f')
path('M762 631L782 644 777 612 M971 631L995 613 982 643','b784b0')
ellipse(881,713,152,122,'$fur')
path('M751 769L716 764 734 742 710 726 755 700 M997 767L1034 762 1019 739 1034 715 1002 695','19152e')
path('M730 703 C706 553 1033 525 1030 703','0b0c1e',1,23)
path('M729 691 C728 549 1022 550 1030 687','9474dd',1,10)
path('M735 672 Q773 580 886 590','e2c6ff',1,4)
path('M729 732 C764 824 988 850 1019 725 Q1035 847 876 844 Q733 848 729 732Z','0e0c1b')
rect(711,678,49,111,'0a091a',21)
rect(710,684,36,95,'$earcup',18)
rect(709,699,5,67,'82ffc7',2)
rect(945,660,99,140,'0b091c',39)
rect(964,657,85,138,'$earcup',37)
rect(974,674,71,107,'171531',31)
rect(984,686,52,84,'332862',25)
path('M995 716l7 25 8 -17 9 17 7 -25','baffa0',1,6)
circle(1009,730,56,'$mint',.26)
path('M850 761Q839 774 829 766 M850 761Q860 774 870 766','c0abec',1,4)
path('M842 750Q850 744 858 750L850 758Z','f5b5c5')
for(const x of [784,897])for(let i=0;i<3;i++)path('M'+(x+i*10)+' 759l-3 6','ff82ac',.7,4)
path('M802 826Q858 859 949 828L949 849Q871 880 802 848Z','826be0')
path('M806 842Q880 873 947 838','b693fe',1,4)
circle(862,859,10,'dcff86')
circle(862,859,36,'$mint',.33)
save('rooftop')

// Release banner using the same artwork as the phone.
const plate = (name,w,h,x=0,y=0) => {
  const b64=fs.readFileSync('app/src/main/res/drawable-nodpi/'+name+'.png').toString('base64')
  return '<image x="'+x+'" y="'+y+'" width="'+w+'" height="'+h+'" xlink:href="data:image/png;base64,'+b64+'"/>'
}
const mark = fs.readFileSync('docs/logo.svg','utf8').match(/<g [^>]+>(.*)<\/g>/)[1]
const banner = '<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" width="1440" height="460" viewBox="0 0 1440 460">'+
  '<defs><linearGradient id="fade"><stop stop-color="#13102a"/><stop offset=".526" stop-color="#191335"/><stop offset=".727" stop-color="#13102a" stop-opacity="0"/></linearGradient></defs>'+
  '<rect width="1440" height="460" fill="#121027"/><g transform="translate(744 -95) scale(.58)">'+
  plate('skyline',1200,1100)+plate('midnight_express',1000,70,30,740)+plate('rooftop',1200,1100)+
  '<ellipse cx="795" cy="719" rx="12" ry="20" fill="#c1ff82"/><ellipse cx="902" cy="719" rx="12" ry="20" fill="#c1ff82"/></g>'+
  '<rect width="1440" height="460" fill="url(#fade)"/><g transform="translate(90 134) scale(1.91)">'+mark+'</g>'+
  '<text x="300" y="280" font-family="Space Grotesk" font-weight="700" fill="white" letter-spacing="-8" font-size="154">Wavelet</text></svg>'
fs.writeFileSync('docs/banner.png',new Resvg(banner,{font:{fontFiles:['app/src/main/res/font/space_grotesk_700.ttf']}}).render().asPng())
