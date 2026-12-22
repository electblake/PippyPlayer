const {test,expect}=require('playwright/test');
const fs=require('node:fs');
const path=require('node:path');

test.use({channel:'msedge',viewport:{width:390,height:844}});

let responseRevision=0;
const stateResponse=({recentUrls,recentUrlNames,...state})=>({hiddenAll:false,archivedPlayers:[],favourites:[],histories:{DEFAULT:{recentUrls,recentUrlNames}},...state,revision:++responseRevision});
const player=id=>({linkedFields:[],face:{saved:false,skipEnabled:false,skipDelay:3,capturing:false,message:''},type:'DEFAULT',favourite:false,sourceRevision:0,sourceRequestId:'',sourceLoading:false,id,name:'Player '+id,url:'',size:30,zoom:1,opacity:100,flipHorizontal:false,flipVertical:false,rotation:0,edgeSoftness:0,fadeFalloff:50,cornerRadius:0,volume:50,detectMusic:false,musicConfidence:30,musicVolume:0,detectTalking:false,talkingConfidence:50,talkingVolume:50,positionReleased:false,position:'BOTTOM_RIGHT',offsetX:0,offsetY:0,cropTop:0,cropRight:0,cropBottom:0,cropLeft:0,sorting:'DEFAULT',repeatOne:false,loopPlaylist:true,showPersonBounds:false,autoCenter:false,centeringSeconds:1,centeringEasing:'SMOOTH',panX:0,panY:0,showRatingOverlay:true,showSpeedOverlay:true,speedOverlayOpacity:100,ratingOverlayOpacity:100,speedOverlayPosition:3,ratingOverlayPosition:9,playlistTags:[],tagId:'',excludeTag:false,playlistLimit:750,skipStars:1,speed:1,effectiveSpeed:1,faceSpeedEnabled:false,absentSpeed:2,absentDelay:1,secondSpeedEnabled:false,secondSpeed:3,secondDelay:5,queueLength:0,queueIndex:0,visible:false,seekable:false,hasPrevious:false,hasNext:false,error:null,loading:false,playbackState:'Stopped',debugText:''});

test('manual capture is isolated per player and clearing removes the preview',async({page})=>{
    const players=[player('1'),player('2')];
    players[0].queueLength=1;
    const state={players,faceCaptureReady:true,recentUrls:[],recentUrlNames:{}};
    let captures=0;
    await page.route('http://pippy.test/**',route=>{
        const r=route.request(),p=new URL(r.url()).pathname;
        if(p==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
        if(p==='/session/state')return route.fulfill({json:stateResponse(state)});
        if(p.startsWith('/session/players/1/face-preview/'))return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/faces/reference.jpg')});
        expect(p).toBe('/session/players/1/face');
        const params=new URLSearchParams(r.postData()),field=params.get('field');
        if(field==='skipDelay'||field==='skipEnabled'){
            players[0].face[field]=JSON.parse(params.get('value'));
            return route.fulfill({body:'OK'});
        }
        expect(['capture','clear']).toContain(field);
        if(field==='clear')players[0].face.skipEnabled=false;
        players[0].face.saved=field==='capture';
        players[0].face.preview=field==='capture'?String(++captures):null;
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    const panel=page.getByRole('tabpanel');
    const group=panel.locator('.face-controls');
    await group.locator('summary').click();
    const toggle=group.getByRole('switch',{name:'Auto-skip unmatched faces'});
    const delay=group.getByRole('spinbutton',{name:'Skip delay (seconds)'});
    await expect(toggle).not.toBeChecked();
    await toggle.click();
    await expect(toggle).not.toBeChecked();
    await expect(group.getByRole('alert')).toHaveText('Use Capture face to save a face first.');
    await expect(delay).toHaveValue('3');
    await delay.fill('5');
    await delay.blur();
    await expect.poll(()=>players[0].face.skipDelay).toBe(5);
    await expect(group.getByRole('button')).toHaveText(['Capture face','Clear face']);
    for(const version of [1,2]){
        await group.getByRole('button',{name:'Capture face'}).click();
        await expect(group.locator('img')).toHaveAttribute('src','/session/players/1/face-preview/'+version);
    }
    await expect(group.locator('[data-face=error]')).toBeEmpty();
    await toggle.click();
    await expect.poll(()=>players[0].face.skipEnabled).toBe(true);
    await page.getByRole('tab',{name:'Player 2'}).click();
    await expect(toggle).not.toBeChecked();
    await expect(delay).toHaveValue('3');
    await expect(group).toHaveAttribute('open','');
    await expect(group.locator('img')).toBeHidden();
    await group.getByRole('button',{name:'Capture face'}).click();
    await expect(group.getByRole('alert')).toHaveText('Play a video to capture a face.');
    await page.getByRole('tab',{name:'Player 1'}).click();
    await expect(toggle).toBeChecked();
    await group.getByText('Clear face').click();
    await expect(toggle).not.toBeChecked();
    await expect(delay).toHaveValue('5');
    await expect(group.locator('img')).toBeHidden();
});

test('Path browses folders by remote, restores focus and replays recents without browsing',async({page})=>{
    const type='STASH_PATH',source='7?sortby=date&sortdir=desc',name='/Videos/A & B';
    const history={recentUrls:[source],recentUrlNames:{[source]:name}};
    const state={players:[{...player('1'),type}],histories:{[type]:history}};
    const requests=[],plays=[];
    await page.route('http://pippy.test/**',route=>{
        const request=route.request(),url=new URL(request.url());
        if(url.pathname==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
        if(url.pathname==='/session/stash/folders'){
            const parent=url.searchParams.get('parent'),q=url.searchParams.get('q');
            if(url.searchParams.get('page')==='2')return route.fulfill({json:{folders:[{id:'9',name:'/Videos/Z',basename:'Z'}],hasNext:false}});
            requests.push([parent,q]);
            const folders=parent==='7'?[]:parent==='5'||q?[{id:'7',name,basename:'A & B'}]:[{id:'5',name:'/Videos',basename:'Videos'}];
            return route.fulfill({json:{folders,hasNext:parent==='5'}});
        }
        const body=new URLSearchParams(request.postData());
        plays.push([body.get('url'),body.get('selectionName')]);
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    const field=page.getByRole('searchbox',{name:'Path',exact:true});
    const button=name=>page.getByRole('button',{name,exact:true});
    await field.focus();
    await expect(button(name)).toBeVisible();
    expect(requests).toEqual([]);
    await field.press('Enter');
    await expect(button('/Videos')).toBeFocused();
    await page.keyboard.press('Enter');
    await expect(button('Play /Videos')).toBeFocused();
    await button('Next folders').click();
    await expect(button('Z')).toBeFocused();
    await button('Previous folders').click();
    await expect(button('A & B')).toBeFocused();
    await page.keyboard.press('ArrowUp');
    await page.keyboard.press('ArrowDown');
    await expect(button('A & B')).toBeFocused();
    await page.keyboard.press('Enter');
    await expect(button('Play '+name)).toBeFocused();
    await page.keyboard.press('ArrowLeft');
    await expect(button('A & B')).toBeFocused();
    await page.keyboard.press('Enter');
    await expect(button('Play '+name)).toBeFocused();
    expect(plays).toEqual([]);
    await page.keyboard.press('Enter');
    await expect.poll(()=>plays.length).toBe(1);
    await field.focus();
    await expect(field).toHaveValue(name);
    await expect(button(name)).toBeHidden();
    await button('Clear path').click();
    await field.focus();
    await field.press('ArrowDown');
    await expect(button(name)).toBeFocused();
    await page.keyboard.press('Enter');
    await expect.poll(()=>plays).toEqual([[source,name],[source,name]]);
    await field.fill('A & B');
    await expect(button(name)).toBeVisible();
    expect(requests.at(-1)).toEqual([null,'A & B']);
    state.players[0].sourceRequestId='empty';
    await expect(page.locator('#player-1-status')).toHaveText('No matching scenes in this folder.');
});

for(const type of ['STASH_TAG','STASH_PERFORMER','STASH_SCENES','STASH_PATH']){
    test(type+' searches, replays and removes recent selections across tabs',async({page})=>{
        const source=type==='STASH_SCENES'?'42':'42?sortby=title&sortdir=asc';
        const history={recentUrls:[source],recentUrlNames:{[source]:'Sample & Co'}};
        const state={players:['1','2'].map(id=>({...player(id),type})),histories:{[type]:history}};
        const searches=[],plays=[];
        await page.route('http://pippy.test/**',async route=>{
            const request=route.request(),url=new URL(request.url());
            if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
            if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
            if(url.pathname.startsWith('/session/stash/'))searches.push(url.pathname);
            if(url.pathname==='/session/stash/scene-filters')return route.fulfill({json:[{id:'42',name:'Sample & Co'}]});
            const body=new URLSearchParams(request.postData());
            if(url.pathname==='/session/players/1/source')plays.push([body.get('url'),body.get('selectionName')]);
            if(url.pathname==='/session/players/2/recent-url-delete'){
                history.recentUrls=history.recentUrls.filter(value=>value!==body.get('url'));
                delete history.recentUrlNames[body.get('url')];
            }
            return route.fulfill({body:'OK'});
        });
        await page.goto('http://pippy.test/session');
        const panel=page.getByRole('tabpanel');
        await panel.getByText('Recent selections (1)').click();
        const search=panel.getByLabel('Search recent selections');
        await search.fill('missing');
        await expect(panel.getByText('No matching selections.')).toBeVisible();
        await search.fill('PLE');
        await panel.getByRole('button',{name:'Sample & Co',exact:true}).click();
        await expect.poll(()=>plays.slice()).toEqual([[source,'Sample & Co']]);
        await expect(panel.locator('.stash-search').first()).toHaveValue('Sample & Co');
        expect(await panel.locator('[data-control="sorting"]').count()).toBe(0);
        if(type!=='STASH_SCENES'){
            await expect(panel.getByLabel('Sort scenes by')).toHaveValue('title');
            await expect(panel.getByRole('combobox',{name:'Direction'})).toHaveValue('asc');
        }else{
            await expect(panel.getByLabel('Sort scenes by')).toHaveValue('');
        }
        await panel.getByLabel('Sort scenes by').selectOption('random');
        await expect(panel.getByLabel('Direction')).toBeDisabled();
        await expect.poll(()=>plays[1]).toEqual(['42?sortby=random','Sample & Co']);
        await page.locator('#player-selector-2').click();
        await panel.getByText('Recent selections (1)').click();
        await panel.getByRole('button',{name:'Delete Sample & Co from recent selections'}).click();
        await expect(panel.getByText('Recent selections (0)')).toBeVisible();
        await page.locator('#player-selector-1').click();
        await expect(panel.getByText('Recent selections (0)')).toBeVisible();
        expect(searches).toEqual(type==='STASH_SCENES'?['/session/stash/scene-filters']:[]);
    });
}

test('Tag selection shows loading and an empty result next to the picker',async({page})=>{
    const tag={...player('1'),type:'STASH_TAG'};
    const state={players:[tag],histories:{STASH_TAG:{recentUrls:[],recentUrlNames:{}}}};
    let finish;
    const pending=new Promise(resolve=>{finish=resolve;});
    await page.route('http://pippy.test/**',async route=>{
        const request=route.request(),url=new URL(request.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
        if(url.pathname==='/session/stash/tags')return route.fulfill({json:{count:1,tags:[{id:'42',name:'Sample'}]}});
        if(url.pathname==='/session/players/1/source'){
            const body=new URLSearchParams(request.postData());
            Object.assign(tag,{sourceRequestId:body.get('requestId'),sourceRevision:1,sourceLoading:true});
            await pending;
            Object.assign(tag,{sourceLoading:false,url:body.get('url')});
        }
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    const status=page.locator('[data-control="status"]');
    await expect(status).toBeEmpty();
    await page.getByRole('button',{name:'Search tags'}).click();
    await page.getByRole('button',{name:'Sample'}).click();
    await expect(status).toHaveText('Loading scenes…');
    finish();
    await expect(status).toHaveText('No scenes match this tag and the current filters.');
    await expect(status).toBeInViewport();
});

for(const kind of ['Performer','Tag']){
    test(kind+' shows recent choices on focus and clear, and searches current text',async({page})=>{
        const type='STASH_'+kind.toUpperCase(),queries=[],plays=[];
        const history={recentUrls:['7?sortby=date','8'],recentUrlNames:{'7?sortby=date':'Seven','8':'Eight'}};
        const state={players:[{...player('1'),type}],histories:{[type]:history}};
        await page.route('http://pippy.test/**',route=>{
            const req=route.request(),url=new URL(req.url());
            if(url.pathname==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
            if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
            if(url.pathname.startsWith('/session/stash/')){
                const name=url.searchParams.get('q');
                queries.push(name);
                return route.fulfill({json:[{id:'1',name:name+' result'}]});
            }
            if(url.pathname.endsWith('/source'))plays.push(Object.fromEntries(new URLSearchParams(req.postData())));
            return route.fulfill({body:'OK'});
        });
        await page.goto('http://pippy.test/session');
        const input=page.getByLabel(kind+' name',{exact:true}),choices=page.locator('.suggestions').first().locator('button');
        await expect(page.locator('#player-1-recentSources')).not.toHaveAttribute('open','');
        await input.focus();
        await expect(choices).toHaveText(['Seven','Eight']);
        expect(queries).toEqual([]);
        for(const term of ['Alpha','Beta']){
            await input.fill(term);
            const icon=page.getByRole('button',{name:'Search '+kind.toLowerCase()+'s'});
            const a=await input.boundingBox(),b=await icon.boundingBox();
            expect(b.x).toBeGreaterThanOrEqual(a.x+a.width);
            expect(Math.abs(a.y-b.y)).toBeLessThan(8);
            await icon.click();
            await expect(choices).toHaveText([term+' result']);
            expect(queries.at(-1)).toBe(term);
            await choices.first().focus();
            await page.getByRole('button',{name:'Dismiss results'}).click();
            await expect(icon).toBeFocused({timeout:1000});
            await expect(input).toHaveValue(term);
            await expect(choices).toHaveCount(0);
            await expect(page.getByRole('button',{name:'Search '+kind.toLowerCase()+'s'})).toBeVisible();
        }
        await input.clear();
        await expect(choices).toHaveText(['Seven','Eight']);
        await choices.first().click();
        await expect.poll(()=>plays[0]).toMatchObject({selectionName:'Seven',url:'7?sortby=date&sortdir=desc'});
        await expect(input).toHaveValue('Seven');
        const clear=page.getByRole('button',{name:'Clear '+kind.toLowerCase()+' name'});
        await clear.click();
        await expect(input).not.toBeFocused();
        await expect(input).toHaveValue('');
        await expect(clear).toBeHidden();
        expect(plays).toHaveLength(1);
        await expect(choices).toHaveCount(0);
    });
    test('Stash '+kind+' searches partial names and reorders the selected record',async({page})=>{
        await page.setViewportSize({width:390,height:844});
        const type='STASH_'+kind.toUpperCase();
        const state={players:[player('1')],histories:{DEFAULT:{recentUrls:[],recentUrlNames:{}},[type]:{recentUrls:[],recentUrlNames:{}}}};
        const sources=[];
        let release;
        const delayed=new Promise(resolve=>{release=resolve;});
        const endpoint='/session/stash/'+kind.toLowerCase()+'s';
        await page.route('http://pippy.test/**',async route=>{
            const request=route.request(),url=new URL(request.url());
            if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
            if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
            if(url.pathname==='/session/players'){
                const added={...player('2'),type:new URLSearchParams(request.postData()).get('type')};
                state.players.push(added);
                return route.fulfill({json:added});
            }
            if(url.pathname===endpoint){
                const query=url.searchParams.get('q');
                if(query==='A')await delayed;
                return route.fulfill({json:query==='A &'?[{id:'1',name:'A & B'},{id:'9',name:'A & C'}]:[]});
            }
            if(url.pathname==='/session/players/2/source')sources.push(new URLSearchParams(request.postData()).get('url'));
            return route.fulfill({body:'OK'});
        });
        await page.goto('http://pippy.test/session');
        await page.locator('#addPlayer').click();
        await page.getByRole('dialog').getByText('Stash '+kind+' Player').click();
        const search=page.getByLabel(kind+' name',{exact:true});
        await page.getByLabel('Sort scenes by').selectOption('title');
        const oldRequest=page.waitForRequest('**'+endpoint+'?q=A');
        await search.fill('A');
        await oldRequest;
        await search.fill('A &');
        const buttons=page.locator('.suggestions button');
        await expect(buttons).toHaveText(['A & B','A & C']);
        const late=page.waitForResponse('**'+endpoint+'?q=A');
        release();
        await late;
        await buttons.last().click();
        await expect(search).toHaveValue('A & C');
        await expect.poll(()=>sources.slice()).toEqual(['9?sortby=title&sortdir=desc']);
        await page.getByRole('combobox',{name:'Direction'}).selectOption('asc');
        await expect.poll(()=>sources[1]).toBe('9?sortby=title&sortdir=asc');
        const orientation=page.getByLabel('Orientation');
        await orientation.selectOption('PORTRAIT');
        await expect.poll(()=>sources[2]).toBe('9?sortby=title&sortdir=asc&orientation=PORTRAIT');
        await orientation.selectOption('LANDSCAPE');
        await expect.poll(()=>sources[3]).toBe('9?sortby=title&sortdir=asc&orientation=LANDSCAPE');
        await search.fill('Missing');
        await page.getByLabel('Sort scenes by').selectOption('date');
        await expect(page.getByRole('tabpanel').locator('.suggestions').first()).toHaveText('No matches');
        expect(sources).toHaveLength(4);
    });
}

test('saved scene filters scroll to the last selection without typing',async({page})=>{
    const filters=Array.from({length:60},(_,i)=>({id:String(i+1),name:'Filter '+(i+1),orientation:'PORTRAIT'}));
    const state={players:[{...player('1'),type:'STASH_SCENES'}],histories:{STASH_SCENES:{recentUrls:[],recentUrlNames:{}}}};
    const plays=[];
    await page.route('http://pippy.test/**',async route=>{
        const request=route.request(),url=new URL(request.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
        if(url.pathname==='/session/stash/scene-filters')return route.fulfill({json:filters});
        if(url.pathname==='/session/players/1/source'){
            const body=new URLSearchParams(request.postData());
            plays.push([body.get('url'),body.get('selectionName')]);
        }
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    const search=page.getByLabel('Saved scene filter'),buttons=page.locator('.suggestions button');
    const groups=page.getByRole('tabpanel').locator(':scope > details.card');
    await expect(groups.locator(':scope > summary')).toHaveText(['Playback','Playlist',/^Recent selections/,'Position','Face Detection','Person Detection','Audio Detection','Sizing','Display','Overlays','Cropping','Flip and Rotate']);
    await expect(groups.nth(1).locator('label').first()).toHaveText('Saved scene filter');
    await expect(groups.nth(1).getByLabel('Orientation')).toBeVisible();
    await search.focus();
    await expect(buttons).toHaveCount(filters.length);
    await search.press('ArrowDown');
    await page.keyboard.press('Escape');
    await expect(search).toBeFocused();
    await expect(buttons).toHaveCount(0);
    await search.blur();
    await search.focus();
    await expect(buttons.last()).not.toBeInViewport();
    await buttons.last().scrollIntoViewIfNeeded();
    await expect(buttons.last()).toBeInViewport();
    await buttons.last().click();
    await expect.poll(()=>plays.slice()).toEqual([['60','Filter 60']]);
    await expect(search).toHaveValue('Filter 60');
    await expect(page.getByLabel('Orientation')).toHaveValue('PORTRAIT');
    await page.getByLabel('Orientation').selectOption('LANDSCAPE');
    await expect.poll(()=>plays[1]).toEqual(['60?orientation=LANDSCAPE','Filter 60']);
    await expect(buttons).toHaveCount(0);
});

test('saved scene search matches partial names and submits only the selected ID',async({page})=>{
    const state={players:[{...player('1'),type:'STASH_SCENES'}],histories:{STASH_SCENES:{recentUrls:[],recentUrlNames:{}}},debugEnabled:false};
    let source,reads=0;
    await page.route('http://pippy.test/**',async route=>{
        const request=route.request(),url=new URL(request.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname==='/session/state'){reads++;return route.fulfill({json:stateResponse(state)});}
        if(url.pathname==='/session/stash/scene-filters')return route.fulfill({json:[
            {id:'1',name:'Other'},{id:'2',name:'Sample A'},{id:'3',name:'Sample B'}
        ]});
        if(url.pathname==='/session/players/1/source')source=new URLSearchParams(request.postData()).get('url');
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    const search=page.getByLabel('Saved scene filter');
    await search.fill('MpL');
    await expect(page.locator('.suggestions button')).toHaveText(['Sample A','Sample B']);
    await expect.poll(()=>reads).toBeGreaterThan(1);
    await expect(search).toHaveValue('MpL');
    await search.clear();
    await expect(page.locator('.suggestions button')).toHaveText(['Other','Sample A','Sample B']);
    await search.fill('MpL');
    await search.press('Enter');
    expect(source).toBeUndefined();
    await search.press('ArrowDown');
    await page.keyboard.press('ArrowDown');
    await expect(page.getByRole('button',{name:'Sample B'})).toBeFocused();
    await page.keyboard.press('Enter');
    await expect.poll(()=>source).toBe('3');
    await expect(search).toHaveValue('Sample B');
    await expect(page.locator('.suggestions button')).toHaveCount(0);
});

test('source error survives polling, layout changes, tab switches and reload until the next source attempt',async({page})=>{
    const state={players:[player('1'),player('2')],recentUrls:[],recentUrlNames:{},debugEnabled:false};
    const failure='java.io.IOException: Server returned HTTP response code: 500 for URL: http://upnp.test/ctl\n    at app.pippyplayer.tv.DlnaPlaylist.load(DlnaPlaylist.kt:42)';
    let attempts=0,reads=0;
    await page.route('http://pippy.test/**',async route=>{
        const request=route.request(),url=new URL(request.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname==='/session/state'){reads++;return route.fulfill({json:stateResponse(state)});}
        if(url.pathname==='/session/players/1/source'){
            attempts++;
            state.players[0].sourceRevision++;
            state.players[0].sourceRequestId=new URLSearchParams(request.postData()).get('requestId');
            if(attempts===1){state.players[0].error=failure;return route.fulfill({status:500,body:'Internal Server Error'});}
            state.players[0].error=null;state.players[0].queueLength=1;state.players[0].playbackState='Playing';
        }
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    await page.locator('#player-1-url').fill('http://stash.test/performers/1');
    await page.locator('#player-panel-1 .primary').click();
    await expect(page.locator('#player-1-requestError')).toHaveText('Couldn’t load the source.');
    const initialReads=reads;
    await expect.poll(()=>reads,{timeout:10000}).toBeGreaterThanOrEqual(initialReads+3);
    await expect(page.locator('#player-1-requestError')).toHaveText('Couldn’t load the source.');
    await page.getByText('Playback',{exact:true}).filter({visible:true}).click();
    await page.locator('#player-1-volume').fill('27');
    await page.locator('#player-1-volume').dispatchEvent('change');
    await page.getByRole('tab',{name:'Player 2',exact:true}).click();
    await expect(page.locator('#player-2-requestError')).toBeHidden();
    await page.getByRole('tab',{name:'Player 1',exact:true}).click();
    await expect(page.locator('#player-1-requestError')).toHaveText('Couldn’t load the source.');
    await page.reload();
    await expect(page.locator('#player-1-requestError')).toHaveText('Couldn’t load the source.');
    await page.getByText('Playlist',{exact:true}).filter({visible:true}).click();
    await page.locator('#player-1-url').fill('http://media.test/video');
    await page.locator('#player-panel-1 .primary').click();
    await expect(page.locator('#player-1-requestError')).toBeHidden();
    await expect(page.locator('#player-1-status')).toHaveText('Playing');
    expect(attempts).toBe(2);
});

test('HTTP response error stays readable even when state has no media error',async({page})=>{
    const state={players:[player('1')],recentUrls:[],recentUrlNames:{},debugEnabled:false};
    let reads=0;
    await page.route('http://pippy.test/**',async route=>{
        const url=new URL(route.request().url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname==='/session/state'){reads++;return route.fulfill({json:stateResponse(state)});}
        if(url.pathname.endsWith('/source'))return route.fulfill({status:500,body:'Original source failure https://private.test/video?token=secret ApiKey: secret'});
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    await page.locator('#player-1-url').fill('http://media.test/video');
    await page.locator('#player-panel-1 .primary').click();
    await expect(page.locator('#player-1-requestError')).toHaveText('Couldn’t load the source.');
    const initialReads=reads;
    await expect.poll(()=>reads,{timeout:10000}).toBeGreaterThanOrEqual(initialReads+3);
    await expect(page.locator('#player-1-requestError')).toHaveText('Couldn’t load the source.');
    await expect(page.locator('#player-panel-1 .primary')).toBeEnabled();
    await expect(page.locator('#player-1-status')).not.toHaveClass('loading');
    await page.getByText('Debug',{exact:true}).click();
    await page.locator('#copyRemote').click();
    await page.evaluate(()=>{const paste=document.createElement('textarea');paste.id='copied';document.body.append(paste);paste.focus();});
    await page.keyboard.press('Control+V');
    await expect(page.locator('#copied')).toHaveValue(/REMOTE POST \/players\/1\/source 500 Internal Server Error\nOriginal source failure/);
    await expect(page.locator("#copied")).not.toHaveValue(/private|secret/);

});

test('playing state hides a stale spinner without hiding retained request errors',async({page})=>{
    const state={players:[player('1'),{...player('2'),playing:true,loading:true,loadingText:'Loading…',queueLength:1778,playbackState:'Playing',error:'Previous source request failed'}],recentUrls:[],recentUrlNames:{},debugEnabled:false};
    await page.route('http://pippy.test/**',async route=>{
        if(new URL(route.request().url()).pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        return route.fulfill({json:stateResponse(state)});
    });
    await page.goto('http://pippy.test/session');
    await page.getByRole('tab',{name:'Player 2',exact:true}).click();
    await expect(page.locator('#player-2-status')).toHaveText('Playing');
    await expect(page.locator('#player-2-status')).not.toHaveClass('loading');
    await expect(page.locator('#player-2-status')).toHaveAttribute('aria-busy','false');
    await expect(page.locator('#player-2-requestError')).toHaveText('Previous source request failed');
    await expect(page.locator('#player-2-nowPlaying')).toHaveText('1 / 1778');
});

test('slow state requests do not accumulate overlapping polling requests',async({page})=>{
    const state={players:[player('1')],recentUrls:[],recentUrlNames:{},debugEnabled:false};
    let reads=0,release;
    await page.clock.install();
    await page.route('http://pippy.test/**',async route=>{
        if(new URL(route.request().url()).pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        reads++;
        if(reads===2)await new Promise(resolve=>release=resolve);
        return route.fulfill({json:stateResponse(state)});
    });
    await page.goto('http://pippy.test/session');
    await page.getByRole('tab',{name:'Player 1',exact:true}).waitFor();
    await page.clock.runFor(1600);
    await expect.poll(()=>reads).toBe(2);
    await page.clock.runFor(6000);
    expect(reads).toBe(2);
    release();
});

test('controls sync across remotes while URL drafts survive and config writes change only one field',async({page})=>{
    const state={players:[player('1'),player('2')],recentUrls:[],recentUrlNames:{},debugEnabled:false};
    const configs=[];
    await page.route('http://pippy.test/**',async route=>{
        const req=route.request(),url=new URL(req.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
        const fields=new URLSearchParams(req.postData());
        if(url.pathname.endsWith('/config')){configs.push([...fields.keys()]);state.players[0].volume=Number(fields.get('volume'));}
        if(url.pathname.endsWith('/source')){
            expect([...fields.keys()].sort()).toEqual(['limit','requestId','url']);
            Object.assign(state.players[0],{sourceRevision:1,sourceRequestId:fields.get('requestId'),url:fields.get('url'),playing:true,queueLength:1,playbackState:'Playing'});
        }
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    await page.locator('#player-1-url').fill('https://draft.test/video');
    Object.assign(state.players[0],{size:60,zoom:2,volume:80,position:'TOP_LEFT',url:'https://other-remote.test/video'});
    await expect(page.locator('#player-1-size')).toHaveValue('60');
    await expect(page.locator('#player-1-volume')).toHaveValue('80');
    await expect(page.locator('#player-1-url')).toHaveValue('https://draft.test/video');
    await page.getByText('Playback',{exact:true}).filter({visible:true}).click();
    await page.locator('#player-1-volume').fill('17');
    await expect.poll(()=>configs.length).toBe(1);
    expect(configs).toEqual([['volume']]);
    expect(state.players[0].size).toBe(60);
    expect(state.players[1].volume).toBe(50);
    await page.getByText('Playlist',{exact:true}).filter({visible:true}).click();
    await page.locator('#player-panel-1 .primary').click();
    await expect(page.locator('#player-1-status')).toHaveText('Playing');
    expect(configs.length).toBe(1);
});

test('an older state response cannot resurrect a deleted player',async({page})=>{
    const state={players:[player('1'),player('2')],recentUrls:[],recentUrlNames:{},debugEnabled:false};
    let reads=0,release;
    await page.clock.install();
    await page.route('http://pippy.test/**',async route=>{
        const req=route.request(),url=new URL(req.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(req.method()==='DELETE'){state.players=state.players.filter(p=>p.id!=='1');return route.fulfill({body:'OK'});}
        const snapshot=structuredClone(stateResponse(state));reads++;
        if(reads===2)await new Promise(resolve=>release=resolve);
        return route.fulfill({json:snapshot});
    });
    await page.goto('http://pippy.test/session');
    await page.getByRole('tab',{name:'Player 1',exact:true}).waitFor();
    await page.clock.runFor(1600);
    await expect.poll(()=>reads).toBe(2);
    await page.getByRole('button',{name:'Delete Player 1',exact:true}).click();
    await expect(page.locator('#player-panel-1')).toHaveCount(0);
    await expect(page.getByRole('button',{name:'Rename Player 1',exact:true})).toHaveCount(0);
    release();
    await page.clock.runFor(2000);
    await expect(page.locator('#player-panel-1')).toHaveCount(0);
    await expect(page.getByRole('tab',{name:'Player 2',exact:true})).toHaveAttribute('aria-selected','true');
});

test('position shares expansion across players and sends only the edited screen offset',async({page})=>{
    const state={players:[player('1'),player('2')],recentUrls:[],recentUrlNames:{},debugEnabled:false};
    const writes=[];
    await page.route('http://pippy.test/**',async route=>{
        const req=route.request(),url=new URL(req.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
        expect(url.pathname).toBe('/session/players/1/config');
        const fields=[...new URLSearchParams(req.postData())];
        writes.push(fields);
        for(const [field,value] of fields)state.players[0][field]=Number(value);
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    const first=page.locator('#player-panel-1');
    const position=first.getByText('Position',{exact:true});
    const x=first.getByRole('slider',{name:/^Horizontal screen offset/,includeHidden:true});
    const y=first.getByRole('slider',{name:/^Vertical screen offset/,includeHidden:true});
    await page.getByText('Position',{exact:true}).filter({visible:true}).click();
    await expect(first.getByRole('button',{name:'8',exact:true})).toBeVisible();
    await position.click();
    await expect(x).toBeHidden();
    await page.getByText('Sizing',{exact:true}).filter({visible:true}).click();
    await expect(first.getByRole('slider',{name:/^Size/})).toBeVisible();
    await page.getByRole('tab',{name:'Player 2',exact:true}).click();
    await expect(page.locator('#player-panel-2').getByRole('slider',{name:/^Horizontal screen offset/,includeHidden:true})).toHaveValue('0');
    await page.getByRole('tab',{name:'Player 1',exact:true}).click();
    await expect(x).toBeHidden();
    await position.click();
    await x.fill('-24');
    await y.fill('13');
    await expect.poll(()=>writes).toEqual(expect.arrayContaining([[['offsetX','-24']],[['offsetY','13']]]));
    expect(writes).toHaveLength(2);
    await expect(first.locator('#player-1-offsetXValue')).toHaveText('-24%');
    await expect(first.locator('#player-1-offsetYValue')).toHaveText('13%');
    await page.reload();
    await expect(x).toBeVisible();
    await expect(x).toHaveValue('-24');
    await expect(y).toHaveValue('13');
    await expect(first.getByRole('button',{name:'15',exact:true})).toHaveAttribute('aria-pressed','true');
});

test('renaming a tab updates its labels across remotes and preserves the player and its URL draft',async({page,context})=>{
    const state={players:[player('1'),player('2')],recentUrls:[],recentUrlNames:{},debugEnabled:false};
    const names=[];
    await context.route('http://pippy.test/**',async route=>{
        const req=route.request(),url=new URL(req.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
        expect(req.method()).toBe('POST');
        expect(url.pathname).toBe('/session/players/2/name');
        const name=new URLSearchParams(req.postData()).get('name');
        names.push(name);
        state.players[1].name=name;
        return route.fulfill({body:'OK'});
    });
    const otherRemote=await context.newPage();
    await otherRemote.goto('http://pippy.test/session');
    await page.goto('http://pippy.test/session');
    await page.getByRole('tab',{name:'Player 1',exact:true}).press('ArrowRight');
    await page.locator('#player-2-url').fill('https://draft.test/video');
    await page.getByRole('tab',{name:'Player 2',exact:true}).press('Tab');
    const pencil=page.getByRole('button',{name:'Rename Player 2',exact:true});
    await expect(page.locator('#addPlayer')).toBeFocused();
    await page.keyboard.press('Tab');
    await expect(page.locator('#scrollTop')).toBeFocused();
    await page.keyboard.press('Tab');
    await expect(page.locator('#groupMenu')).toBeFocused();
    await page.keyboard.press('Tab');
    await expect(pencil).toBeFocused();
    page.once('dialog',dialog=>dialog.dismiss());
    await page.keyboard.press('Enter');
    expect(names).toEqual([]);

    const name='Kitchen & <TV>';
    page.once('dialog',dialog=>dialog.accept(name));
    await page.keyboard.press('Enter');
    await expect(page.getByRole('tab',{name,exact:true})).toHaveAttribute('aria-selected','true');
    await expect(page.locator('[data-player-name]')).toHaveCount(0);
    await expect(page.getByRole('button',{name:'Delete '+name,exact:true})).toBeVisible();
    await expect(page.locator('#player-2-url')).toHaveValue('https://draft.test/video');
    await expect(otherRemote.getByRole('tab',{name,exact:true})).toBeVisible();
    await expect(otherRemote.getByRole('tab',{name:'Player 1',exact:true})).toHaveAttribute('aria-selected','true');
    await page.reload();
    await page.getByRole('tab',{name,exact:true}).click();
    await expect(page.getByRole('button',{name:'Rename '+name,exact:true})).toBeVisible();
    expect(names).toEqual([name]);
});

test('cropping edits a single edge on the active player and restores all four edges on reload',async({page})=>{
    const state={players:[player('1'),{...player('2'),offsetX:12,cropTop:-7,cropRight:-12,cropBottom:-9}],recentUrls:[],recentUrlNames:{},debugEnabled:false};
    const writes=[];
    await page.route('http://pippy.test/**',async route=>{
        const req=route.request(),url=new URL(req.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
        expect(url.pathname).toBe('/session/players/2/config');
        const fields=[...new URLSearchParams(req.postData())];
        writes.push(fields);
        for(const [field,value] of fields)state.players[1][field]=Number(value);
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    await page.getByRole('tab',{name:'Player 2',exact:true}).click();
    const second=page.locator('#player-panel-2');
    const left=second.locator('[data-control="cropLeft"]');
    await expect(left).toBeHidden();
    await second.getByText('Cropping',{exact:true}).click();
    await left.fill('-21');
    await expect.poll(()=>writes).toEqual([[['cropLeft','-21']]]);
    await expect(second.locator('#player-2-cropLeftValue')).toHaveText('-21%');
    await expect(second.getByRole('slider',{name:/^Horizontal screen offset/,includeHidden:true})).toHaveValue('12');
    await page.reload();
    await expect(page.getByRole('tab',{name:'Player 2',exact:true})).toHaveAttribute('aria-selected','true');
    await page.getByRole('tab',{name:'Player 1',exact:true}).click();
    await expect(page.locator('#player-1-cropLeft')).toBeVisible();
    await expect(page.locator('#player-panel-1').getByRole('slider',{name:/^Left crop/})).toHaveValue('0');
    await page.getByRole('tab',{name:'Player 2',exact:true}).click();
    await expect(second.getByRole('slider',{name:/^Top crop/})).toHaveValue('-7');
    await expect(second.getByRole('slider',{name:/^Right crop/})).toHaveValue('-12');
    await expect(second.getByRole('slider',{name:/^Bottom crop/})).toHaveValue('-9');
    await expect(left).toHaveValue('-21');
});

test('limit and cancel target only the pending playlist, including after reload',async({page})=>{
    const current={...player('1'),queueLength:3,playing:true};
    const state={players:[current],recentUrls:[],recentUrlNames:{}};
    let submitted,finish;
    const pending=new Promise(resolve=>finish=resolve);
    const cancellations=[];
    await page.route('http://pippy.test/**',async route=>{
        const req=route.request(),pathName=new URL(req.url()).pathname;
        if(pathName==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
        if(pathName==='/session/state')return route.fulfill({json:stateResponse(state)});
        const fields=new URLSearchParams(req.postData());
        if(pathName.endsWith('/source')){
            submitted=Object.fromEntries(fields);
            Object.assign(current,{sourceRequestId:submitted.requestId,sourceRevision:1,sourceLoading:true});
            await pending;
        }
        if(pathName.endsWith('/cancel-source')){
            cancellations.push(fields.get('requestId'));
            Object.assign(current,{sourceRequestId:'',sourceRevision:2,sourceLoading:false});
        }
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    const cancel=page.getByRole('button',{name:'Cancel',exact:true}),limit=page.getByLabel('Limit',{exact:true});
    await page.getByText('Playlist',{exact:true}).filter({visible:true}).click();
    await expect(limit).toHaveValue('750');
    await expect(cancel).toBeHidden();
    await limit.fill('12');
    await page.getByLabel('Video URL',{exact:true}).fill('http://media.test/list.m3u');
    await page.locator('#player-panel-1 .primary').click();
    await expect(cancel).toBeVisible();
    await expect.poll(()=>submitted?.limit).toBe('12');
    await cancel.click();
    await expect.poll(()=>cancellations.slice()).toEqual([submitted.requestId]);
    finish();
    await expect(cancel).toBeHidden();
    await expect(page.locator('#player-1-status')).toHaveText('Playing');
    Object.assign(current,{sourceRequestId:'cached',sourceRevision:3,sourceLoading:true});
    await page.reload();
    await expect(cancel).toBeVisible();
    await cancel.click();
    await expect.poll(()=>cancellations.slice()).toEqual([submitted.requestId,'cached']);
    await expect(cancel).toBeHidden();
});

test('skip threshold follows sorting and only applies to players with ratings',async({page})=>{
    const types=['DEFAULT','STASH_API','STASH_DLNA','STASH_TAG','STASH_PERFORMER','STASH_SCENES','STASH_PATH'];
    const players=types.map((type,i)=>({...player(String(i)),type}));
    const histories=Object.fromEntries(types.map(type=>[type,{recentUrls:[],recentUrlNames:{}}]));
    await page.route('http://pippy.test/**',route=>{
        const req=route.request(),endpoint=new URL(req.url()).pathname;
        if(endpoint==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
        if(endpoint==='/session/state')return route.fulfill({json:stateResponse({players,histories})});
        expect(endpoint).toBe('/session/players/3/skip-stars');
        players[3].skipStars=Number(new URLSearchParams(req.postData()).get('stars'));
        players[3].allSkipped=true;
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    await expect(page.locator('[data-control=skipStars]')).toHaveCount(6);
    await expect(page.locator('.stash-order + label > [data-control=skipStars]')).toHaveCount(5);
    await page.locator('#player-selector-3').click();
    const threshold=page.getByRole('tabpanel').getByLabel('Skip ratings at or below');
    await expect(threshold).toHaveValue('1');
    await threshold.selectOption('2');
    await expect(page.locator('#player-3-status')).toHaveText('All videos skipped by rating.');
    expect(players[3].skipStars).toBe(2);
    expect(players[2].skipStars).toBe(1);
});

test('reload sees pending source work and playback completion independently of a source HTTP response',async({page})=>{
    const state={players:[{...player('1'),sourceRevision:1,sourceRequestId:'pending',sourceLoading:true}],recentUrls:[],recentUrlNames:{},debugEnabled:false};
    await page.route('http://pippy.test/**',async route=>{
        if(new URL(route.request().url()).pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        return route.fulfill({json:stateResponse(state)});
    });
    await page.goto('http://pippy.test/session');
    await expect(page.locator('#player-1-status')).toHaveText('Loading source…');
    await expect(page.locator('#player-panel-1 .primary')).toBeDisabled();
    await expect(page.locator('#player-panel-1 [data-action=stop]')).toBeEnabled();
    Object.assign(state.players[0],{sourceLoading:false,playing:true,queueLength:1,playbackState:'Playing'});
    await expect(page.locator('#player-1-status')).toHaveText('Playing');
    await expect(page.locator('#player-panel-1 .primary')).toBeEnabled();
    await expect(page.locator('#player-1-status')).not.toHaveClass('loading');
});

test('stop aborts the local pending request without a stale error or a stuck loading state',async({page})=>{
    const state={players:[player('1')],recentUrls:[],recentUrlNames:{},debugEnabled:false};
    const errors=[];page.on('pageerror',error=>errors.push(error.message));
    let release;
    await page.route('http://pippy.test/**',async route=>{
        const req=route.request(),url=new URL(req.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
        if(url.pathname.endsWith('/source')){
            Object.assign(state.players[0],{sourceLoading:true,sourceRevision:1,sourceRequestId:new URLSearchParams(req.postData()).get('requestId')});
            await new Promise(resolve=>release=resolve);
        }
        if(url.pathname.endsWith('/stop')){Object.assign(state.players[0],{sourceLoading:false,sourceRevision:2,sourceRequestId:''});release();}
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    await page.locator('#player-1-url').fill('https://slow.test/video');
    await page.locator('#player-panel-1 .primary').click();
    await expect(page.locator('#player-panel-1 [data-action=stop]')).toBeEnabled();
    await page.getByText('Playback',{exact:true}).filter({visible:true}).click();
    await page.locator('#player-panel-1 [data-action=stop]').click();
    await expect(page.locator('#player-panel-1 .primary')).toBeEnabled();
    await expect(page.locator('#player-1-requestError')).toBeHidden();
    await expect(page.locator('#player-1-status')).not.toHaveClass('loading');
    expect(errors).toEqual([]);
});

test('selecting a different recent URL supersedes a pending source without stale errors',async({page})=>{
    const state={players:[player('1')],recentUrls:['https://new.test/video'],recentUrlNames:{},debugEnabled:false};
    const errors=[];page.on('pageerror',error=>errors.push(error.message));
    const sources=[];let releaseOld;
    await page.route('http://pippy.test/**',async route=>{
        const req=route.request(),url=new URL(req.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
        if(url.pathname.endsWith('/source')){
            const fields=new URLSearchParams(req.postData());sources.push(fields.get('url'));
            Object.assign(state.players[0],{sourceRevision:sources.length,sourceRequestId:fields.get('requestId'),sourceLoading:true});
            if(sources.length===1){await new Promise(resolve=>releaseOld=resolve);return route.fulfill({status:500,body:'Old cancelled request'});}
            Object.assign(state.players[0],{sourceLoading:false,url:fields.get('url'),playing:true,queueLength:1,playbackState:'Playing'});
            releaseOld();
        }
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    await page.locator('#player-1-url').fill('https://old.test/video');
    await page.locator('#player-panel-1 .primary').click();
    await expect.poll(()=>sources.length).toBe(1);
    await page.locator('#player-1-recentSources summary').click();
    await page.locator('#player-1-recentUrls .recent-select').click();
    await expect(page.locator('#player-1-status')).toHaveText('Playing');
    await expect(page.locator('#player-1-requestError')).toBeHidden();
    await expect(page.locator('#player-1-url')).toHaveValue('https://new.test/video');
    expect(sources).toEqual(['https://old.test/video','https://new.test/video']);
    expect(errors).toEqual([]);
});

test('authoritative completed source state clears loading before its HTTP reply arrives',async({page})=>{
    const state={players:[player('1')],recentUrls:[],recentUrlNames:{},debugEnabled:false};
    let release;
    await page.route('http://pippy.test/**',async route=>{
        const req=route.request(),url=new URL(req.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
        if(url.pathname.endsWith('/source')){
            const fields=new URLSearchParams(req.postData());
            Object.assign(state.players[0],{sourceRevision:1,sourceRequestId:fields.get('requestId'),sourceLoading:false,playing:true,queueLength:1,playbackState:'Playing'});
            await new Promise(resolve=>release=resolve);
        }
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    await page.locator('#player-1-url').fill('https://media.test/video');
    await page.locator('#player-panel-1 .primary').click();
    await expect(page.locator('#player-1-status')).toHaveText('Playing');
    await expect(page.locator('#player-panel-1 .primary')).toBeEnabled();
    await expect(page.locator('#player-1-status')).not.toHaveClass('loading');
    release();
});

test('recent URLs delete after the pencil, retain focus and stay deleted across players and reload',async({page})=>{
    const first='https://media.test/first',second='https://media.test/second';
    const state={players:[player('1'),player('2')],recentUrls:[first,second],recentUrlNames:{[first]:'First',[second]:'Second'},debugEnabled:false};
    let deleted;
    await page.route('http://pippy.test/**',async route=>{
        const request=route.request(),url=new URL(request.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
        if(url.pathname==='/session/players/1/recent-url-delete'){
            expect(request.method()).toBe('POST');
            deleted=new URLSearchParams(request.postData()).get('url');
            state.recentUrls=state.recentUrls.filter(url=>url!==deleted);
            delete state.recentUrlNames[deleted];
            return route.fulfill({body:'OK'});
        }
        throw new Error('Unexpected request: '+request.url());
    });
    await page.goto('http://pippy.test/session');
    await page.locator('#player-1-recentSources summary').click();
    const list=page.locator('#player-1-recentUrls');
    await expect(list.locator('li').first().locator('button')).toHaveCount(3);
    await expect(list.locator('li').first().locator('button').nth(1)).toHaveAccessibleName('Edit name for First');
    await expect(list.locator('li').first().locator('button').nth(2)).toHaveAccessibleName('Delete First from recent URLs');
    await list.getByRole('button',{name:'Delete First from recent URLs',exact:true}).click();
    await expect.poll(()=>deleted).toBe(first);
    await expect(list.locator('li')).toHaveCount(1);
    await expect(list.getByRole('button',{name:'Delete Second from recent URLs',exact:true})).toBeFocused();
    await expect(page.locator('#player-1-recentCount')).toHaveText('(1)');
    await page.getByRole('tab',{name:'Player 2',exact:true}).click();
    await expect(page.locator('#player-2-recentSources')).toHaveAttribute('open','');
    await expect(page.locator('#player-2-recentUrls li')).toHaveCount(1);
    await page.reload();
    await expect(page.getByRole('tab',{name:'Player 2',exact:true})).toHaveAttribute('aria-selected','true');
    await page.getByRole('tab',{name:'Player 1',exact:true}).click();
    await expect(page.locator('#player-1-recentSources')).toHaveAttribute('open','');
    await expect(list.locator('li')).toHaveCount(1);
    for(const colorScheme of ['light','dark']){
        await page.emulateMedia({colorScheme});
        await expect(list.locator('.recent-select')).toHaveCSS('font-size','13px');
        await expect(list.locator('.recent-select')).toHaveCSS('border-radius','0px');
        expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);
        await page.screenshot({path:'artifacts/recent-urls-'+colorScheme+'.png',fullPage:true});
    }
    await list.getByRole('button',{name:'Delete Second from recent URLs',exact:true}).click();
    await expect(page.locator('#player-1-historySearch')).toBeFocused();
    await expect(list.locator('li')).toHaveCount(0);
    await expect(page.locator('#player-1-historyEmpty')).toBeHidden();
    await expect(page.locator('#player-1-recentCount')).toHaveText('(0)');
});

test.describe('mobile remote',()=>{
    test.use({isMobile:true,hasTouch:true});

    test('sticky tabs, player actions, cache and independent slider resets',async({page})=>{
        const current={...player('1'),rotation:-200,opacity:65,edgeSoftness:34,fadeFalloff:20,cornerRadius:40,volume:71,size:60,zoom:2,offsetX:-27,offsetY:19,cropLeft:-8,cropRight:-9,cropTop:-10,cropBottom:-11};
        const writes=[];
        await page.route('http://pippy.test/**',route=>{
            const req=route.request(),url=new URL(req.url());
            if(url.pathname==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
            if(url.pathname==='/session/state')return route.fulfill({json:stateResponse({players:[current],recentUrls:[],recentUrlNames:{},debugEnabled:false})});
            if(url.pathname==='/session/playlist-cache/clear')return route.fulfill({body:'OK'});
            expect(url.pathname).toBe('/session/players/1/config');
            const fields=Object.fromEntries(new URLSearchParams(req.postData()));
            writes.push(fields);
            Object.assign(current,fields);
            return route.fulfill({body:'OK'});
        });
        await page.goto('http://pippy.test/session');
        const panel=page.getByRole('tabpanel');
        await expect(panel.locator('.player-heading button svg')).toHaveCount(3);
        await expect(page.locator('#playerTabs .rename-player')).toHaveCount(0);
        await panel.getByRole('button',{name:'Clear playlist cache'}).tap();
        await expect(panel.getByText(/Playlist cache cleared/)).toBeVisible();
        await panel.getByText('Cropping',{exact:true}).tap();
        await expect(panel.locator('.reset-range svg')).toHaveCount(29);
        const expected=[];
        for(const [field,label,value] of [['volume','volume',50],['offsetX','horizontal screen offset',0],['offsetY','vertical screen offset',0],['size','size',30],['zoom','zoom',1],['panX','horizontal pan',0],['panY','vertical pan',0],['opacity','opacity',100],['edgeSoftness','edge softness',0],['fadeFalloff','fade falloff',50],['cornerRadius','corner radius',0],['cropTop','top crop',0],['cropRight','right crop',0],['cropBottom','bottom crop',0],['cropLeft','left crop',0],['rotation','rotation',0]]){
            await panel.locator('#player-1-'+field).evaluate(input=>input.closest('details').open=true);
            const reset=panel.getByRole('button',{name:'Reset '+label});
            await reset.tap();
            expected.push({[field]:String(value)});
            await expect.poll(()=>writes).toEqual(expected);
            await expect(page.locator('#player-1-'+field)).toHaveValue(String(value));
            await expect(page.locator('#player-1-'+field+'Value')).toHaveText(field==='zoom'?'1.0×':field==='rotation'?'0°':value+'%');
        }
        expect(await page.evaluate(()=>window.scrollY)).toBeGreaterThan(0);
        expect((await page.locator('.player-navigation').boundingBox()).y).toBe(0);
    });

    test('top-level groups include Debug and leave nested favourites alone',async({page})=>{
        await page.route('http://pippy.test/session',route=>route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')}));
        await page.route('http://pippy.test/session/state',route=>route.fulfill({json:stateResponse({players:[player('1')],recentUrls:[],recentUrlNames:{}})}));
        await page.goto('http://pippy.test/session');
        const groups=page.locator('.player-panel > details, #developerTools');
        const open=page.locator('.player-panel > details[open], #developerTools[open]');
        const favourites=page.locator('#player-1-favouriteSources');
        await favourites.locator('summary').click();
        await expect(open).toHaveCount(1);
        for(const group of await groups.all()){
            if(!await group.evaluate(el=>el.open))await group.locator(':scope > summary').click();
            await expect(open).toHaveCount(1);
            await expect(group).toHaveAttribute('open','');
            await expect(favourites).toHaveAttribute('open','');
        }
        const debug=page.locator('#developerTools');
        for(const expanded of [true,false]){
            if(!expanded)await debug.locator('summary').click();
            const gaps=await groups.evaluateAll(items=>items.slice(1).map((item,i)=>item.getBoundingClientRect().top-items[i].getBoundingClientRect().bottom));
            expect(new Set(gaps)).toEqual(new Set([12]));
            await expect(debug).toHaveCSS('margin-bottom','12px');
        }
    });

    test('touch grabs preserve values, reach endpoints, jump on track taps and scroll vertically',async({page})=>{
        const current={...player('1'),queueLength:1};
        await page.route('http://pippy.test/**',route=>{
            const request=route.request(),pathName=new URL(request.url()).pathname;
            if(pathName==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
            if(pathName==='/session/state')return route.fulfill({json:stateResponse({players:[current],recentUrls:[],recentUrlNames:{}})});
            current.volume=Number(new URLSearchParams(request.postData()).get('volume'));
            return route.fulfill({body:'OK'});
        });
        await page.goto('http://pippy.test/session');
        const input=page.locator('#player-1-volume');
        await expect(input).toBeVisible();
        await input.evaluate(element=>element.scrollIntoView({block:'center'}));
        const initialScroll=await page.evaluate(()=>window.scrollY);
        const {x,y,width,height}=await input.boundingBox();
        const cdp=await page.context().newCDPSession(page);
        const touch=(type,dx,dy=0)=>cdp.send('Input.dispatchTouchEvent',{type,touchPoints:type==='touchEnd'?[]:[{x:x+dx,y:y+height/2+dy}]});
        for(const selector of ['.range label','.range output','.slider','.slider span']){
            await expect(page.locator(selector).first()).toHaveCSS('user-select','none');
        }
        await touch('touchStart',width/2);
        await page.waitForTimeout(650);
        await touch('touchEnd');
        await expect(input).toHaveValue('50');
        expect(await page.evaluate(()=>window.getSelection().toString())).toBe('');
        for(const [value,side,target] of [[50,-12,0],[0,12,100],[100,-12,0]]){
            const start=18+(width-36)*value/100+side;
            await touch('touchStart',start);
            await expect(input).toHaveValue(String(value));
            await touch('touchMove',start+side/4);
            await expect(input).toHaveValue(String(value));
            await touch('touchMove',target?width:0);
            await touch('touchEnd');
            await expect.poll(()=>current.volume).toBe(target);
        }
        await page.touchscreen.tap(x+width/2,y+height/2);
        await expect.poll(()=>current.volume).toBe(50);
        await touch('touchStart',width/2);
        for(let y=0;y<160;y+=15)await touch('touchMove',width/2,-y);
        await touch('touchEnd');
        await expect.poll(()=>page.evaluate(()=>window.scrollY)).toBeGreaterThan(initialScroll);
        expect(current.volume).toBe(50);
    });

    test('touch targets fit the phone and slider fills follow player updates',async({page})=>{
        const current={...player('1'),offsetX:-50};
        await page.route('http://pippy.test/session',route=>route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')}));
        await page.route('http://pippy.test/session/state',route=>route.fulfill({json:stateResponse({players:[current],recentUrls:[],recentUrlNames:{},debugEnabled:false})}));
        await page.goto('http://pippy.test/session');
        await expect(page.getByRole('tab')).toBeVisible();
        const targets=page.locator('[role=tab],.rename-player,#addPlayer,#scrollTop,#pauseAll,#stopAll,#groupMenu,#hideAll,.playback button');
        await page.getByText('Playback',{exact:true}).filter({visible:true}).click();
        for(const button of await targets.all()){
            const {x,width,height}=await button.boundingBox();
            expect(Math.min(width,height)).toBeGreaterThanOrEqual(44);
            expect(x).toBeGreaterThanOrEqual(0);
            expect(x+width).toBeLessThanOrEqual(390);
        }
        const add=page.locator('#addPlayer');
        const box=await add.boundingBox(),icon=await add.locator('svg').boundingBox();
        expect(icon.x+icon.width/2).toBeCloseTo(box.x+box.width/2);
        expect(icon.y+icon.height/2).toBeCloseTo(box.y+box.height/2);
        await page.getByText('Position',{exact:true}).filter({visible:true}).click();
        const offset=page.locator('[data-control="offsetX"]');
        const fillRatio=()=>offset.evaluate(input=>(input.nextElementSibling.offsetWidth+8-18)/(input.offsetWidth-36));
        await expect.poll(fillRatio).toBeCloseTo(0.25,1);
        current.offsetX=50;
        await expect.poll(fillRatio).toBeCloseTo(0.75,1);
        await page.getByRole('button',{name:'Add player'}).tap();
        const dialog=page.getByRole('dialog');
        await expect(dialog).toBeInViewport({ratio:1});
        await dialog.getByText('Cancel').tap();
        await expect(dialog).toBeHidden();
    });

    test('rapid taps keep the viewport stable and send one command per tap',async({page})=>{
        const current={...player('1'),seekable:true,elapsed:60000,duration:3600000,queueLength:1};
        const commands=[];
        let release;
        const pending=new Promise(resolve=>release=resolve);
        await page.route('http://pippy.test/**',async route=>{
            const request=route.request(),url=new URL(request.url());
            if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
            if(url.pathname==='/session/state')return route.fulfill({json:stateResponse({players:[current],recentUrls:[],recentUrlNames:{},debugEnabled:false})});
            if(url.pathname.endsWith('/config')){
                current.position=new URLSearchParams(request.postData()).get('position');
                commands.push(current.position);
                if(commands.length===1)await pending;
            }else commands.push(url.pathname.split('/').pop());
            return route.fulfill({body:'OK'});
        });
        await page.goto('http://pippy.test/session');
        await expect(page.locator('html')).toHaveCSS('touch-action','pan-x pan-y');
        for(const name of ['scrubber','volume']){
            await expect(page.locator('[data-control="'+name+'"]')).toHaveCSS('touch-action','pan-y');
        }
        const viewport=()=>page.evaluate(()=>[visualViewport.scale,visualViewport.pageLeft,visualViewport.pageTop]);
        for(const [selector,command] of [['[data-position="TOP_LEFT"]','TOP_LEFT'],['[data-action="toggle-repeat"]','toggle-repeat']]){
            const button=page.locator(selector);
            await button.evaluate(el=>el.closest('details').open=true);
            await button.scrollIntoViewIfNeeded();
            const before=await viewport();
            const {x,y,width,height}=await button.boundingBox();
            for(let i=0;i<10;i++)await page.touchscreen.tap(x+width/2,y+height/2);
            await expect.poll(()=>commands.slice()).toEqual(Array(10).fill(command));
            expect(await viewport()).toEqual(before);
            await expect(button).toHaveCSS('-webkit-user-select','none');
            commands.length=0;
        }
        const other=page.locator('[data-position="TOP_RIGHT"]');
        await expect(other).toBeDisabled();
        release();
        await expect(other).toBeEnabled();
        const address=page.locator('[data-control="url"]');
        await expect(address).toHaveCSS('user-select','text');
        await page.getByText('Playlist',{exact:true}).click();
        await address.fill('https://example.test/video');
        await address.selectText();
        expect(await address.evaluate(el=>el.selectionEnd-el.selectionStart)).toBe(26);
    });
});

test('positions are reserved across players during writes and freed after moves and deletion',async({page})=>{
    const state={players:[player('1'),{...player('2'),position:'TOP_LEFT'}],recentUrls:[],recentUrlNames:{},debugEnabled:false};
    let release;
    await page.route('http://pippy.test/**',async route=>{
        const req=route.request(),url=new URL(req.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname.endsWith('/config')){
            await new Promise(resolve=>release=resolve);
            state.players[0].position=new URLSearchParams(req.postData()).get('position');
            return route.fulfill({body:'OK'});
        }
        if(req.method()==='DELETE'){state.players.splice(0,1);return route.fulfill({body:'OK'});}
        return route.fulfill({json:stateResponse(state)});
    });
    await page.goto('http://pippy.test/session');
    const first=page.locator('#player-panel-1'),second=page.locator('#player-panel-2');
    await expect(first.locator('[data-position="TOP_LEFT"]')).toBeDisabled();
    await expect(second.locator('[data-position="BOTTOM_RIGHT"]')).toBeDisabled();
    await page.getByText('Position',{exact:true}).filter({visible:true}).click();
    await first.locator('[data-position="MIDDLE_CENTER_RIGHT"]').click();
    await expect.poll(()=>typeof release).toBe('function');
    await expect(first.locator('[data-position="TOP_RIGHT"]')).toBeDisabled();
    await page.getByRole('tab',{name:'Player 2',exact:true}).click();
    await expect(second.locator('[data-position="MIDDLE_CENTER_RIGHT"]')).toBeDisabled();
    await expect(second.locator('[data-position="BOTTOM_RIGHT"]')).toBeDisabled();
    release();
    await expect(second.locator('[data-position="BOTTOM_RIGHT"]')).toBeEnabled();
    await expect(second.locator('[data-position="MIDDLE_CENTER_RIGHT"]')).toBeDisabled();
    await page.getByRole('tab',{name:'Player 1',exact:true}).click();
    await first.getByRole('button',{name:'Delete Player 1',exact:true}).click();
    await expect(second.locator('[data-position="MIDDLE_CENTER_RIGHT"]')).toBeEnabled();
});

test('nine reservations leave six available and fifteen disable adding players',async({page})=>{
    const positions=['TOP_LEFT','TOP_CENTER','TOP_RIGHT','MIDDLE_LEFT','MIDDLE_CENTER','MIDDLE_RIGHT','BOTTOM_LEFT','BOTTOM_CENTER','BOTTOM_RIGHT'];
    const state={players:positions.map((position,i)=>({...player(String(i+1)),position})),recentUrls:[],recentUrlNames:{},debugEnabled:false};
    await page.route('http://pippy.test/**',route=>new URL(route.request().url()).pathname==='/session'
        ?route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')})
        :route.fulfill({json:stateResponse(state)}));
    await page.goto('http://pippy.test/session');
    const grid=page.locator('#player-1-positions');
    await page.getByText('Position',{exact:true}).filter({visible:true}).click();
    await expect(page.getByRole('button',{name:'Add player',exact:true})).toBeEnabled();
    await expect(grid.locator('button:enabled[aria-pressed=false]')).toHaveCount(6);
    for(const width of [390,1100]){
        await page.setViewportSize({width,height:844});
        const buttons=grid.getByRole('button');
        await expect(buttons).toHaveText(Array.from({length:15},(_,i)=>String(i+1)));
        const boxes=await buttons.evaluateAll(items=>items.map(b=>b.getBoundingClientRect().toJSON()));
        expect(new Set(boxes.map(b=>b.x)).size).toBe(5);
        expect(new Set(boxes.map(b=>b.y)).size).toBe(3);
        for(const [i,box] of boxes.entries()){
            expect(box.x).toBe(boxes[i%5].x);
            expect(box.y).toBe(boxes[i-i%5].y);
            expect(box.right).toBeLessThanOrEqual(width);
            await expect(buttons.nth(i)).toHaveAccessibleName(String(i+1));
        }
    }
    const additions=[];
    for(const row of ['TOP','MIDDLE','BOTTOM'])for(const side of ['LEFT','RIGHT']){
        const position=row+'_CENTER_'+side;
        await expect(grid.locator('[data-position="'+position+'"]')).toBeEnabled();
        additions.push({...player(String(10+additions.length)),position});
    }
    state.players.push(...additions);
    await expect(page.getByRole('button',{name:'Add player',exact:true})).toBeDisabled();
    await expect(page.locator('#player-panel-1 [data-position]:disabled')).toHaveCount(14);
    await expect(page.locator('#player-panel-1 [data-position="TOP_LEFT"]')).toBeEnabled();
    state.players[1].positionReleased=true;
    await expect(page.locator('#player-panel-1 [data-position="TOP_CENTER"]')).toBeEnabled();
    await expect(page.locator('#player-panel-2 [aria-pressed=true][data-position]')).toHaveCount(0);
    await expect(page.getByRole('button',{name:'Add player',exact:true})).toBeEnabled();
});

test('playback error choices sync with TV settings',async({page})=>{
    const state={players:[],recentUrls:[],recentUrlNames:{},playbackErrors:'WAIT'};
    await page.route('http://pippy.test/**',route=>{
        const pathname=new URL(route.request().url()).pathname;
        if(pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(pathname==='/session/playback-errors'){
            state.playbackErrors=new URLSearchParams(route.request().postData()).get('action');
            return route.fulfill({body:'OK'});
        }
        return route.fulfill({json:stateResponse(state)});
    });
    await page.goto('http://pippy.test/session');
    const debug=page.locator('#developerTools');
    const select=debug.getByLabel('Playback errors');
    await expect(select).toBeHidden();
    await debug.locator('summary').click();
    await expect(select).toBeVisible();
    await expect(select).toHaveValue('WAIT');
    await select.selectOption({label:'Next after 3 seconds'});
    await expect.poll(()=>state.playbackErrors).toBe('NEXT');
    state.playbackErrors='TRANSCODE';
    await expect(select).toHaveValue('TRANSCODE');
    await select.selectOption({label:'Wait for Next'});
    await expect.poll(()=>state.playbackErrors).toBe('WAIT');
});

async function pasteLogs(page,selector){
    await page.locator(selector).click();
    await expect(page.locator(selector)).toHaveText('Copied');
    await page.evaluate(()=>{
        const field=document.createElement('textarea');
        field.id='pasted';
        document.body.append(field);
        field.focus();
    });
    await page.keyboard.press('Control+V');
    return page.locator('#pasted').evaluate(field=>{field.remove();return field.value;});
}

test('Debug copies each source independently on demand over HTTP',async({page})=>{
    let reads=0;
    await page.route('http://pippy.test/**',route=>{
        const pathname=new URL(route.request().url()).pathname;
        if(pathname==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
        if(pathname==='/session/diagnostics')return route.fulfill({body:'2026-12-21T00:00:00Z SERVICE '+(++reads)+' token=secret'});
        return route.fulfill({json:stateResponse({players:[player('1')],recentUrls:[],recentUrlNames:{}})});
    });
    await page.goto('http://pippy.test/session');
    await page.getByText('Debug',{exact:true}).click();
    await expect(page.locator('#developerTools textarea,#logFilters')).toHaveCount(0);
    await page.evaluate(()=>window.dispatchEvent(new ErrorEvent('error',{message:'Browser only'})));
    expect(reads).toBe(0);
    const server=page.locator('#copyServer'),remote=page.locator('#copyRemote');
    expect(await pasteLogs(page,'#copyServer')).toBe('2026-12-21T00:00:00Z SERVICE 1 [credential]');
    await expect(server).toHaveText('Copied');
    await expect(server).toBeDisabled();
    await expect(remote).toBeEnabled();
    const browser=await pasteLogs(page,'#copyRemote');
    expect(browser).toContain('Browser only');
    expect(browser).not.toContain('SERVICE');
    await expect(remote).toBeDisabled();
    await expect(remote).toHaveText('Copied');
    await expect(server).toHaveText('Copy server logs');
    await expect(remote).toHaveText('Copy remote logs');
    expect(await pasteLogs(page,'#copyServer')).toContain('SERVICE 2');
    await page.evaluate(()=>document.execCommand=()=>false);
    await remote.click();
    await expect(remote).toHaveText('Copy remote logs');
    await expect(remote).toBeEnabled();
});

test('a transient failure recovers and two hung checks expose the offline snapshot',async({page})=>{
    let reads=0;
    await page.route('http://pippy.test/session',route=>route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')}));
    await page.route('http://pippy.test/session/state',route=>{
        reads++;
        if(reads===2)return route.abort();
        if(reads>3)return;
        const serverLogs=route.request().headers()['x-diagnostics']?'APP START https://private.test/a':'';
        return route.fulfill({json:stateResponse({players:[player('1')],recentUrls:[],recentUrlNames:{},serverLogs})});
    });
    await page.goto('http://pippy.test/session');
    await expect(page.locator('#controllerError')).toBeVisible();
    await expect(page.locator('#controllerError')).toBeHidden();
    await expect(page.getByRole('tab')).toBeVisible();
    await expect(page.locator('#outage')).toBeVisible({timeout:17000});
    await expect(page.locator('main')).toBeHidden();
    await expect(page.locator('#snapshotTime')).toContainText('Server logs captured');
    expect(await pasteLogs(page,'#copySnapshot')).toBe('APP START [URL]');
    expect(await pasteLogs(page,'#copyOffline')).toContain('REMOTE GET /state');
    await page.evaluate(()=>Object.defineProperty(navigator,'share',{value:report=>window.sent=report.text}));
    await page.locator('#sendLogs').click();
    const report=await page.evaluate(()=>window.sent);
    expect(report).toMatch(/APP START .*Remote errors.*REMOTE GET/s);
    expect(report).not.toContain('private.test');
});

test('favourites are shared, searchable, playable and removable across players',async({page})=>{
    const entry={uri:'http://media.test/current.mp4',title:'Current video',durationSeconds:12,mimeType:'video/mp4'};
    const state={players:[{...player('1'),queueLength:2},player('2')],recentUrls:['http://media.test/list.m3u'],recentUrlNames:{},favourites:[],debugEnabled:false};
    const sources=[];
    await page.route('http://pippy.test/**',async route=>{
        const req=route.request(),url=new URL(req.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
        if(url.pathname==='/session/players/1/favourite'){state.players[0].favourite=!state.players[0].favourite;state.favourites=state.players[0].favourite?[entry]:[];}
        if(url.pathname==='/session/players/2/source'){
            sources.push(Object.fromEntries(new URLSearchParams(req.postData())));
            state.players[1].queueLength=1;state.players[1].favourite=true;
        }
        if(url.pathname==='/session/favourite-delete'){expect(new URLSearchParams(req.postData()).get('uri')).toBe(entry.uri);state.favourites=[];state.players.forEach(p=>p.favourite=false);}
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    await page.getByRole('button',{name:'Add current video to favourites',exact:true}).click();
    await expect(page.locator('#player-panel-1 [data-action="favourite"]')).toHaveAttribute('aria-pressed','true');
    await expect(page.locator('#player-1-recentCount')).toHaveText('(1)');
    await page.getByRole('button',{name:'Remove current video from favourites',exact:true}).click();
    await expect(page.locator('#player-panel-1 [data-action="favourite"]')).toHaveAttribute('aria-pressed','false');
    await expect(page.locator('#player-1-favouriteCount')).toHaveText('(0)');
    await expect(page.locator('#player-1-favouriteSources')).not.toHaveAttribute('open','');
    await page.getByRole('button',{name:'Add current video to favourites',exact:true}).click();
    await expect(page.locator('#player-1-favouriteCount')).toHaveText('(1)');
    await page.getByRole('tab',{name:'Player 2',exact:true}).click();
    await expect(page.locator('#player-panel-2 [data-action="favourite"]')).toBeDisabled();
    await page.getByRole('tabpanel').getByText('Playlist',{exact:true}).click();
    await page.locator('#player-2-favouriteSources summary').click();
    await expect(page.locator('#player-2-favouriteUrls .recent-select')).toHaveText('Current video');
    await page.locator('#player-2-favouriteSearch').fill('absent');
    await expect(page.locator('#player-2-favouriteEmpty')).toHaveText('No matching favourites.');
    await page.locator('#player-2-favouriteSearch').fill('current');
    await page.locator('#player-2-favouriteUrls .recent-select').click();
    await expect.poll(()=>sources.length).toBe(1);
    expect(sources[0]).toMatchObject({url:'favourites:',favouriteUri:entry.uri});
    await page.locator('#player-2-favouriteSources summary').click();
    await page.getByRole('button',{name:'Play favourites',exact:true}).click();
    await expect.poll(()=>sources.length).toBe(2);
    expect(sources[1].favouriteUri).toBeUndefined();
    await page.locator('#player-2-favouriteSources summary').click();
    await page.getByRole('button',{name:'Remove Current video from favourites',exact:true}).click();
    await expect(page.locator('#player-2-favouriteSearch')).toBeFocused();
    await expect(page.locator('#player-2-playFavourites')).toBeDisabled();
    await page.getByRole('tab',{name:'Player 1',exact:true}).click();
    await expect(page.locator('#player-1-favouriteCount')).toHaveText('(0)');
    await expect(page.locator('#player-panel-1 [data-action="favourite"]')).toBeEnabled();
});
test('Playback shows only the player title above the slider and wraps long filenames',async({page})=>{
    await page.setViewportSize({width:320,height:760});
    const current={...player('1'),queueLength:2,playbackTitle:''};
    await page.route('http://pippy.test/session',route=>route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')}));
    await page.route('http://pippy.test/session/state',route=>route.fulfill({json:stateResponse({players:[current],recentUrls:[],recentUrlNames:{}})}));
    await page.goto('http://pippy.test/session');
    const title=page.locator('.timeline [data-control=playbackTitle]');
    await expect(page.getByLabel('Playback position')).toBeVisible();
    await expect(title).toBeHidden();
    current.playbackTitle='<b>First</b>';
    await expect(title).toHaveText(current.playbackTitle);
    current.playbackTitle='clip'.repeat(48)+'.mp4';
    await expect(title).toHaveText(current.playbackTitle);
    expect(await title.evaluate(el=>el.scrollWidth<=el.clientWidth &&
        el.getBoundingClientRect().right<=innerWidth &&
        el.getBoundingClientRect().bottom<=el.nextElementSibling.getBoundingClientRect().top)).toBe(true);
});

test('Playback centers the counter between unequal times at phone width',async({page})=>{
    await page.setViewportSize({width:320,height:760});
    const current={...player('1'),elapsed:42000,duration:360000000,queueLength:123456,queueIndex:99998};
    await page.route('http://pippy.test/session',route=>route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')}));
    await page.route('http://pippy.test/session/state',route=>route.fulfill({json:stateResponse({players:[current],recentUrls:[],recentUrlNames:{}})}));
    await page.goto('http://pippy.test/session');
    const row=page.locator('.timeline .row'),counter=row.locator('[data-control=nowPlaying]');
    await expect(counter).toHaveText('99999 / 123456');
    const bounds=await row.boundingBox(),mid=await counter.boundingBox();
    expect(Math.abs(mid.x+mid.width/2-bounds.x-bounds.width/2)).toBeLessThan(1);
    expect(await row.evaluate(el=>el.scrollWidth<=el.clientWidth)).toBe(true);
    current.queueIndex=99999;
    await expect(counter).toHaveText('100000 / 123456');
    current.queueLength=1;
    await expect(counter).toBeHidden();
    await expect(row.locator('[data-control=duration]')).toHaveText('100:00:00');
    for(const step of await page.locator('.delay-step').all()){
        expect(await step.evaluate(el=>el.scrollWidth<=el.clientWidth)).toBe(true);
    }
});

test('remote jumps and scrubs without polling interrupting a drag',async({page})=>{
    const current={...player('1'),seekable:true,elapsed:60000,duration:3600000,queueLength:101,queueIndex:50};
    const actions=[];
    let reads=0;
    await page.route('http://pippy.test/**',async route=>{
        const request=route.request(),url=new URL(request.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname==='/session/state'){
            reads++;
            return route.fulfill({json:stateResponse({players:[current],recentUrls:[],recentUrlNames:{},debugEnabled:false})});
        }
        if(url.pathname.endsWith('/jump'))actions.push(Number(new URLSearchParams(request.postData()).get('offset')));
        if(url.pathname.endsWith('/seek')){
            current.elapsed=Number(new URLSearchParams(request.postData()).get('positionMs'));
            actions.push(current.elapsed);
        }
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    const jumps=page.locator('[data-jump]');
    await expect(jumps).toHaveText(['−50','−10','−5','+5','+10','+50']);
    for(const jump of await jumps.all())await jump.click();
    await expect.poll(()=>actions.slice()).toEqual([-50,-10,-5,5,10,50]);
    const slider=page.getByRole('slider',{name:'Playback position'});
    await expect(slider).toHaveAttribute('aria-valuetext','1:00 of 1:00:00');
    await slider.click();
    await expect.poll(()=>current.elapsed).toBeCloseTo(1800000,-4);
    const {x,y,width}=await slider.boundingBox();
    await page.mouse.move(x+width/2,y+22);
    await page.mouse.down();
    await page.mouse.move(x+width*0.8,y+22);
    const target=Number(await slider.inputValue()),before=reads;
    expect(target).toBeGreaterThan(2700000);
    await expect.poll(()=>reads).toBeGreaterThan(before);
    await expect(slider).toHaveValue(String(target));
    expect(actions).toHaveLength(7);
    await page.mouse.up();
    await expect.poll(()=>current.elapsed).toBe(target);
    current.seekable=false;
    await expect(slider).toBeDisabled();
    await expect(jumps.last()).toBeEnabled();
    current.queueIndex=100;
    await expect(jumps.last()).toBeDisabled();
});

test('adding players selects their source, color and shared history by type',async({page})=>{
    const state={players:[],debugEnabled:false,histories:{
        DEFAULT:{recentUrls:['https://media.test/a'],recentUrlNames:{}},
        STASH_API:{recentUrls:['https://stash.example/scenes/9'],recentUrlNames:{}},
        STASH_DLNA:{recentUrls:['scenes/7'],recentUrlNames:{'scenes/7':'Scene seven'}}
    }};
    await page.route('http://pippy.test/**',async route=>{
        const req=route.request(), url=new URL(req.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
        if(url.pathname==='/session/players'){
            const type=new URLSearchParams(req.postData()).get('type');
            const added={...player(String(state.players.length+1)),type};
            state.players.push(added);
            return route.fulfill({json:added});
        }
        if(url.pathname==='/session/players/2/recent-url-name'){
            const fields=new URLSearchParams(req.postData());
            state.histories.STASH_DLNA.recentUrlNames[fields.get('url')]=fields.get('name');
            return route.fulfill({body:'OK'});
        }
    });
    await page.goto('http://pippy.test/session');
    for(const name of ['Default Player','Stash DLNA Player','Stash DLNA Player']){
        await page.locator('#addPlayer').click();
        await page.getByRole('dialog').getByText(name).click();
        await expect(page.getByRole('tabpanel').locator('.player-kind')).toHaveText(name);
        await expect(page.getByRole('tab',{selected:true})).toHaveText('Player '+state.players.length);
    }
    await expect(page.locator('#player-selector-3')).toHaveCSS('background-color','rgb(107, 76, 58)');
    await expect(page.locator('#player-panel-3 .primary')).toHaveCSS('background-color','rgb(107, 76, 58)');
    await expect(page.locator('#player-3-url')).toHaveAccessibleName('Stash DLNA URL');
    await page.locator('#player-selector-2').click();
    await page.locator('#player-2-recentSources summary').click();
    page.once('dialog',dialog=>dialog.accept('Updated'));
    await page.locator('#player-2-recentUrls .recent-edit').click();
    await expect(page.locator('#player-3-recentUrls .recent-select')).toHaveText('Updated');
    await page.locator('#player-selector-1').click();
    await expect(page.locator('#player-panel-1 .primary')).toHaveCSS('background-color','rgb(32, 92, 153)');
    await expect(page.locator('#player-1-recentUrls .recent-select')).toHaveText('https://media.test/a');
    await page.getByRole('tabpanel').getByText('Playlist',{exact:true}).click();
    await expect(page.locator('#player-1-url')).toHaveAccessibleName('Video URL');
    await page.locator('#addPlayer').click();
    await page.getByRole('dialog').getByText('Stash URL Player').click();
    await expect(page.locator('#player-4-url')).toHaveAccessibleName('Stash URL');
    for(const id of [1,2,4]){
        const groups=page.locator('#player-panel-'+id+' > details.card');
        await expect(groups.locator(':scope > summary')).toHaveText(['Playback','Playlist',/^Recent URLs/,'Position','Face Detection','Person Detection','Audio Detection','Sizing','Display','Overlays','Cropping','Flip and Rotate']);
        await expect(groups.nth(1).locator('[data-control="url"]')).toHaveCount(1);
        if(id===4)await expect(groups.first().locator('[data-control="sorting"]')).toHaveCount(0);
        else await expect(groups.first().locator('[data-control="sorting"] option[value="RANDOM"]')).toHaveText('Random');
        await expect(groups.nth(3).locator('[data-control="positions"]')).toHaveCount(1);
    }
    await expect(page.locator('#player-panel-4 .player-kind')).toHaveText('Stash URL Player');
    const input=page.locator('#player-4-url');
    await input.fill('https://stash.example/tags/7/scenes?sortby=title&sortdir=asc&orientation=PORTRAIT');
    const order=page.getByLabel('Sort scenes by');
    await expect(order).toHaveValue('title');
    await order.selectOption('random');
    await expect(input).toHaveValue('https://stash.example/tags/7/scenes?sortby=random&orientation=PORTRAIT');
    await page.locator('#player-4-recentSources summary').click();
    await expect(page.locator('#player-4-recentUrls .recent-select')).toHaveText('https://stash.example/scenes/9');
    await expect(page.locator('#player-selector-4')).toHaveCSS('background-color','rgb(140, 74, 21)');
});
for(const [type,collection] of [['STASH_TAG','tags'],['STASH_SCENES','saved scene filters']]){
    test(type+' browses and plays without typing',async({page})=>{
        const scenes=type==='STASH_SCENES';
        const state={players:[{...player('1'),type}],histories:{[type]:{recentUrls:[],recentUrlNames:{}}}};
        const plays=[];
        let release;
        const pending=new Promise(resolve=>{release=resolve;});
        await page.route('http://pippy.test/**',async route=>{
            const request=route.request(),url=new URL(request.url());
            if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
            if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
            if(url.pathname==='/session/stash/'+(scenes?'scene-filters':collection)){
                await pending;
                if(plays.length)return route.fulfill({json:scenes?[]:{count:0,[collection]:[]}});
                const last={id:'42',name:'Second choice'};
                if(scenes)return route.fulfill({json:[last]});
                const item=url.searchParams.get('page')==='1'?{id:'12',name:'First choice'}:last;
                return route.fulfill({json:{count:2,[collection]:[item]}});
            }
            if(url.pathname==='/session/players/1/source'){
                const body=new URLSearchParams(request.postData());
                plays.push([body.get('url'),body.get('selectionName')]);
            }
            return route.fulfill({body:'OK'});
        });
        await page.goto('http://pippy.test/session');
        const browse=page.getByRole('button',{name:(scenes?'Browse ':'Search ')+collection});
        await browse.click();
        await expect(page.locator('.suggestions').first()).toHaveText('Loading '+collection+'…');
        release();
        if(!scenes)await page.getByRole('button',{name:'Load more'}).click();
        await page.getByRole('button',{name:'Second choice'}).click();
        await expect.poll(()=>plays.slice()).toEqual([[scenes?'42':'42?sortby=date&sortdir=desc','Second choice']]);
        if(!scenes)await page.getByLabel('Tag name',{exact:true}).clear();
        await browse.click();
        await expect(page.locator('.suggestions').first()).toHaveText('No '+collection+' found.');
    });
}

test('Display streams a drag before release and keeps the latest value per player',async({page})=>{
    const players=[player('1'),player('2')],writes=[];
    let release;
    const first=new Promise(resolve=>{release=resolve;});
    await page.route('http://pippy.test/**',async route=>{
        const request=route.request(),url=new URL(request.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse({players,recentUrls:[],recentUrlNames:{}})});
        const [[field,value]]=new URLSearchParams(request.postData());
        writes.push([url.pathname,field,value]);
        if(writes.length===1)await first;
        players[0][field]=(field.startsWith('flip')||field.endsWith('Advanced'))?value==='true':Number(value);
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    const drag=(field,n)=>page.locator('#player-1-'+field).evaluate((input,value)=>{
        input.value=value;
        input.dispatchEvent(new Event('input',{bubbles:true}));
    },n);
    await drag('opacity',70);
    await expect.poll(()=>writes.length).toBe(1);
    await drag('opacity',35);
    await drag('opacity',0);
    await drag('edgeSoftness',50);
    await expect.poll(()=>players[0].edgeSoftness).toBe(50);
    await expect(page.locator('#player-1-opacity')).toHaveValue('0');
    release();
    await expect.poll(()=>players[0].opacity).toBe(0);
    expect(writes).toEqual(['opacity:70','edgeSoftness:50','opacity:0'].map(pair=>['/session/players/1/config',...pair.split(':')]));
    await page.locator('#player-panel-1').getByText('Display',{exact:true}).click();
    const softness=page.getByRole('switch',{name:'Per-edge softness'});
    const falloff=page.getByRole('switch',{name:'Per-edge fade falloff'});
    const left=page.getByRole('slider',{name:'Left edge softness'});
    const right=page.getByRole('slider',{name:'Right fade falloff'});
    const openSoftness=page.locator('#player-panel-1 [data-group=edgeSoftness] summary');
    await softness.check();
    await openSoftness.click();
    await expect(left).toBeVisible();
    await expect(right).toBeHidden();
    await drag('edgeSoftnessLeft',80);
    await falloff.check();
    await page.locator('#player-panel-1 [data-group=fadeFalloff] summary').click();
    await expect(right).toBeVisible();
    await drag('fadeFalloffRight',25);
    await expect.poll(()=>players[0]).toMatchObject({edgeSoftnessLeft:80,fadeFalloffRight:25});
    await softness.uncheck();
    await expect(left).toBeVisible();
    await openSoftness.click();
    await expect(left).toBeHidden();
    await expect(right).toHaveValue('25');
    await softness.check();
    await openSoftness.click();
    await expect(left).toHaveValue('80');
    await page.getByRole('button',{name:'Reset left edge softness'}).click();
    await page.getByRole('button',{name:'Reset right fade falloff'}).click();
    await expect.poll(()=>players[0]).toMatchObject({edgeSoftnessLeft:0,fadeFalloffRight:50,edgeSoftness:50});
    await page.locator('#player-panel-1').getByText('Flip and Rotate',{exact:true}).click();
    await page.getByRole('switch',{name:'Flip horizontally'}).check();
    await page.getByRole('switch',{name:'Flip vertically'}).check();
    await drag('rotation',-93);
    await expect.poll(()=>players[0]).toMatchObject({flipHorizontal:true,flipVertical:true,rotation:-93});
    await expect(page.locator('#player-1-rotationValue')).toHaveText('-93°');
    await page.locator('#player-selector-2').click();
    await expect(page.locator('#player-2-flipHorizontal')).not.toBeChecked();
    await expect(page.locator('#player-2-rotation')).toHaveValue('0');
    await expect(page.locator('#player-2-opacity')).toHaveValue('100');
    await expect(page.locator('#player-2-edgeSoftness')).toHaveValue('0');
});

test('playlist tags and rating visibility remain independent across players',async({page})=>{
    const types=['STASH_PERFORMER','STASH_TAG','STASH_SCENES','STASH_PATH','STASH_API','STASH_DLNA','DEFAULT'];
    const players=types.map((type,i)=>({...player(String(i)),type,playlistTags:[{id:'5',name:'Blue'},{id:'6',name:'Red'}]}));
    const histories=Object.fromEntries(types.map(type=>[type,{recentUrls:[],recentUrlNames:{}}]));
    const writes=[];
    await page.route('http://pippy.test/**',route=>{
        const req=route.request(),endpoint=new URL(req.url()).pathname;
        if(endpoint==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
        if(endpoint==='/session/state')return route.fulfill({json:stateResponse({players,histories})});
        const fields=new URLSearchParams(req.postData());
        writes.push(endpoint);
        if(endpoint.endsWith('/playlist-tag'))Object.assign(players[0],{tagId:fields.get('tagId'),excludeTag:fields.get('exclude')==='true'});
        if(endpoint.endsWith('/rating-overlay'))players[0].showRatingOverlay=fields.get('enabled')==='true';
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    await expect(page.locator('[data-selection-title]')).toHaveText(types.map(()=>'Playlist'));
    await expect(page.locator('[data-control=playlistTag]')).toHaveCount(5);
    await expect(page.locator('details:has(> summary:text-is("Overlays")) [data-control=showRatingOverlay]')).toHaveCount(6);
    const panel=page.getByRole('tabpanel'),tag=panel.getByLabel('Filter by tag'),mode=panel.getByLabel('Tag mode');
    await tag.selectOption('5');
    await mode.selectOption('exclude');
    await expect.poll(()=>players[0].excludeTag).toBe(true);
    await expect(tag).toHaveValue('5');
    await expect(tag.locator('option')).toHaveText(['All videos','Blue','Red']);
    await tag.selectOption('6');
    await expect.poll(()=>players[0].tagId).toBe('6');
    await expect(mode).toHaveValue('exclude');
    await panel.getByText('Overlays',{exact:true}).click();
    await panel.getByRole('switch',{name:'Show rating overlay'}).click();
    await expect.poll(()=>players[0].showRatingOverlay).toBe(false);
    expect(players[1].showRatingOverlay).toBe(true);
    expect(players[1].tagId).toBe('');
    expect(writes).toEqual([...Array(3).fill('/session/players/0/playlist-tag'),'/session/players/0/rating-overlay']);
    await panel.getByText('Playlist',{exact:true}).click();
    Object.assign(players[0],{sourceRevision:1,tagId:'',excludeTag:false,playlistTags:[{id:'8',name:'Green'}]});
    await expect(tag.locator('option')).toHaveText(['All videos','Green']);
    await expect(tag).toHaveValue('');
    await expect(mode).toHaveValue('include');
});

test('playback keeps the timeline, buttons and volume together without a dropped frames row',async({page})=>{
    const types=['DEFAULT','STASH_API','STASH_DLNA','STASH_TAG','STASH_PERFORMER','STASH_SCENES','STASH_PATH'];
    const players=types.map((type,i)=>({...player(String(i)),type,frameDrops:'Dropped frames: 2'}));
    const histories=Object.fromEntries(types.map(type=>[type,{recentUrls:[],recentUrlNames:{}}]));
    await page.route('http://pippy.test/session',route=>route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')}));
    await page.route('http://pippy.test/session/state',route=>route.fulfill({json:stateResponse({players,histories})}));
    await page.goto('http://pippy.test/session');
    const groups=page.locator('details:has(> .timeline)');
    await expect(groups).toHaveCount(types.length);
    await expect(groups.locator(':scope > .face-speed + .second-speed + label + select[data-control=playbackSpeed] + .range:has([data-control=volume]):last-child')).toHaveCount(types.length);
    await expect(groups.locator('.face-speed small,.face-speed output')).toHaveCount(0);
    await expect(groups.locator('[data-control=loopPlaylist],[data-control=showRatingOverlay]')).toHaveCount(0);
    await expect(page.locator('details:has(> [data-selection-title]) [data-control=loopPlaylist]')).toHaveCount(types.length);
    await expect(groups.locator('.timeline .slider + .row > [data-control=elapsed] + [data-control=nowPlaying] + [data-control=duration]')).toHaveCount(types.length);
    await expect(groups.locator('.frame-drops,.copy-message')).toHaveCount(0);
});

test('Stash stars reflect server ratings across scene changes',async({page})=>{
    const types=['STASH_API','STASH_DLNA','STASH_TAG','STASH_PERFORMER','STASH_SCENES','STASH_PATH'];
    const players=types.map((type,i)=>({...player(String(i)),type,queueLength:2,sceneId:'7'}));
    const histories=Object.fromEntries(types.map(type=>[type,{recentUrls:[],recentUrlNames:{}}]));
    const ratings={'7':60,'8':null};
    await page.route('http://pippy.test/**',route=>{
        const req=route.request(),url=new URL(req.url());
        if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse({players,histories})});
        const fields=new URLSearchParams(req.postData()),id=fields.get('sceneId');
        if(fields.has('stars'))ratings[id]=20*Number(fields.get('stars'));
        return route.fulfill({json:{rating100:ratings[id]}});
    });
    await page.goto('http://pippy.test/session');
    await expect(page.locator('.rating button')).toHaveCount(30);
    await expect(page.locator('[data-action=favourite],[data-control=favouriteSources]')).toHaveCount(0);
    const row=page.getByRole('group',{name:'Scene rating'});
    await expect(row).toHaveText('★★★☆☆');
    for(const value of [2,3,4,3,0,1,0,2,0,3,0,4,0,5,0]){
        const pressed=value||ratings['7']/20;
        await row.getByRole('button',{name:pressed===1?'1 star':pressed+' stars',exact:true}).click();
        await expect(row).toHaveText('★'.repeat(value)+'☆'.repeat(5-value));
        expect(ratings['7']).toBe(value*20);
    }
    await row.getByLabel('5 stars').click();
    await expect(row).toHaveText('★★★★★');
    expect(ratings['7']).toBe(100);
    players[0].sceneId='8';
    await expect(row).toHaveText('☆☆☆☆☆');
    ratings['7']=20;
    players[0].sceneId='7';
    await expect(row).toHaveText('★☆☆☆☆');
});

for(const kind of ['Tag','Performer']){
    test('Stash '+kind+' combines, switches and clears saved filters per player',async({page})=>{
        const type='STASH_'+kind.toUpperCase();
        const players=['1','2'].map(id=>({...player(id),type}));
        const histories={[type]:{recentUrls:[],recentUrlNames:{}}};
        const plays=[];
        await page.route('http://pippy.test/**',route=>{
            const req=route.request(),url=new URL(req.url());
            if(url.pathname==='/session')return route.fulfill({contentType:'text/html',body:fs.readFileSync(path.join(__dirname,'../app/src/main/assets/controller.html'),'utf8')});
            if(url.pathname==='/session/state')return route.fulfill({json:stateResponse({players,histories})});
            if(url.pathname.endsWith('/scene-filters'))return route.fulfill({json:[{id:'8',name:'Short',orientation:'PORTRAIT'},{id:'9',name:'Long'}]});
            if(url.pathname.includes('/stash/'))return route.fulfill({json:[{id:'7',name:'Example'}]});
            if(url.pathname.endsWith('/source'))plays.push(new URLSearchParams(req.postData()).get('url'));
            return route.fulfill({body:'OK'});
        });
        await page.goto('http://pippy.test/session');
        const panel=page.getByRole('tabpanel'),filter=panel.getByLabel('Filter name',{exact:true});
        const groups=panel.locator(':scope > details.card');
        const summary=groups.last().locator(':scope > summary');
        const headers=groups.locator(':scope > summary');
        await expect(headers).toHaveText(['Playback','Playlist',/^Recent selections/,'Position','Face Detection','Person Detection','Audio Detection','Sizing','Display','Overlays','Cropping','Flip and Rotate','Saved scene filter']);
        const source=groups.nth(1);
        await expect(source.locator('label').first()).toHaveText(kind+' name');
        await expect(source.locator('input:visible,select:visible').evaluateAll(controls=>
            controls.slice(0,5).map(control=>control.labels[0].firstChild.textContent.trim())
        )).resolves.toEqual([kind+' name','Sort scenes by','Direction','Skip ratings at or below','Orientation']);
        const playback=groups.first();
        await expect(playback.locator('summary')).toHaveText('Playback');
        await expect(playback.locator('[data-action^="skip-"]')).toHaveText(['−30s','−5s','+5s','+30s']);
        await expect(playback.locator('[data-jump]:disabled')).toHaveCount(6);
        await expect(playback.locator('[data-control=playbackSpeed] option')).toHaveText(['0.5×','1×','1.25×','1.5×','2×','2.5×','3×','4×','6×']);
        await page.getByText('Playback',{exact:true}).filter({visible:true}).click();
        await expect(playback.getByLabel('Playback position')).toBeVisible();
        await expect(playback.getByRole('button',{name:'Previous video'})).toBeVisible();
        await expect(playback.getByRole('button',{name:'Next video'})).toBeVisible();
        await headers.nth(1).click();
        await expect(playback.getByLabel('Playback position')).toBeHidden();
        await expect(source.getByLabel(kind+' name',{exact:true})).toBeVisible();
        await playback.locator('summary').click();

        await expect(source.getByLabel(kind+' name',{exact:true})).toBeHidden();
        await expect(playback.getByLabel('Playback position')).toBeVisible();

        const volume=playback.locator('[data-control="volume"]');
        await expect(volume).toBeVisible();
        await headers.first().click();
        await expect(volume).toBeHidden();
        await headers.first().click();
        await expect(volume).toBeVisible();
        await expect(filter).toBeHidden();
        await summary.click();
        await filter.focus();
        await expect(panel.getByRole('button',{name:'Long'})).toBeVisible();
        await filter.fill('sho');
        await panel.getByRole('button',{name:'Short',exact:true}).click();
        await headers.nth(1).click();
        await expect(summary).toHaveText('Saved scene filter');
        await expect(filter).toBeHidden();
        await expect(panel.getByLabel('Orientation')).toHaveValue('PORTRAIT');
        expect(plays).toEqual([]);
        await panel.getByLabel(kind+' name',{exact:true}).fill('Ex');
        await panel.getByRole('button',{name:'Example'}).click();
        const base='7?sortby=date&sortdir=desc';
        await expect.poll(()=>plays[0]).toBe(base+'&savedFilter=8');
        await panel.getByLabel('Orientation').selectOption('LANDSCAPE');
        await expect.poll(()=>plays[1]).toBe(base+'&savedFilter=8&orientation=LANDSCAPE');
        await page.locator('#player-selector-2').click();
        await expect(filter).toHaveValue('');
        await page.locator('#player-selector-1').click();
        await expect(filter).toHaveValue('Short');
        await summary.click();
        await filter.fill('lon');
        await panel.getByRole('button',{name:'Long',exact:true}).click();
        await expect.poll(()=>plays[2]).toBe(base+'&savedFilter=9');
        await panel.getByRole('button',{name:'Clear filter'}).click();
        await expect.poll(()=>plays[3]).toBe(base);
        await headers.nth(1).click();
        await expect(panel.getByLabel(kind+' name',{exact:true})).toHaveValue('Example');
    });
}

test('archiving the last player and restoring it once retains loop and layout settings',async({page})=>{
    const current={...player('1'),name:'Living room',size:61};
    const state={players:[current],archivedPlayers:[],recentUrls:[],recentUrlNames:{},debugEnabled:false};
    await page.route('http://pippy.test/**',route=>{
        const req=route.request(),url=new URL(req.url());
        if(url.pathname==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
        if(url.pathname==='/session/players/1/loop-playlist')current.loopPlaylist=new URLSearchParams(req.postData()).get('enabled')==='true';
        if(url.pathname==='/session/players/1/archive'){
            state.players=[];
            state.archivedPlayers=[{id:current.id,name:current.name}];
        }
        if(url.pathname==='/session/players/1/restore'){
            state.archivedPlayers=[];
            state.players=[current];
        }
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    const loop=page.getByRole('switch',{name:'Loop Playlist'});
    await expect(loop).toBeChecked();
    await page.getByText('Playback',{exact:true}).filter({visible:true}).click();
    await page.getByText('Playlist',{exact:true}).filter({visible:true}).click();
    await loop.click();
    await expect.poll(()=>current.loopPlaylist).toBe(false);
    await page.getByRole('button',{name:'Archive Living room'}).click();
    await expect(page.getByRole('tab')).toHaveCount(0);
    await page.reload();
    await page.getByRole('button',{name:'Add player'}).click();
    await page.getByRole('dialog').getByRole('button',{name:'Living room'}).click();
    await expect(page.getByRole('tab')).toHaveCount(1);
    await expect(page.getByRole('tab',{selected:true})).toHaveText('Living room');
    await expect(loop).not.toBeChecked();
    await expect(page.locator('#player-1-size')).toHaveValue('61');
    await page.getByRole('button',{name:'Add player'}).click();
    await expect(page.locator('#archivedPlayers button')).toHaveCount(0);
});

test('name selection and results keep the field visible',async({page})=>{
    const type='STASH_TAG';
    const state={players:[{...player('1'),type}],histories:{[type]:{recentUrls:[],recentUrlNames:{}}}};
    await page.route('http://pippy.test/**',route=>{
        const url=new URL(route.request().url());
        if(url.pathname==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
        return route.fulfill({json:Array.from({length:20},(_,i)=>({id:String(i),name:'Tag '+i}))});
    });
    await page.goto('http://pippy.test/session');
    const field=page.getByLabel('Tag name',{exact:true});
    await field.evaluate(el=>{el.value='Sample';el.scrollIntoView({block:'center'});});
    const scroll=()=>page.evaluate(()=>window.scrollY);
    const start=await scroll();
    await field.click();
    expect(await scroll()).toBe(start);
    const selection=()=>field.evaluate(el=>[el.selectionStart,el.selectionEnd]);
    await expect.poll(selection,{timeout:1000}).toEqual([0,6]);
    await page.keyboard.type('Other');
    await expect(field).toHaveValue('Other');
    await expect(page.locator('.suggestions button')).toHaveCount(20);
    expect(await scroll()).toBe(start);
    await field.press('Shift+ArrowLeft');
    expect(await selection()).toEqual([4,5]);
    await field.press('Tab');
    await field.focus();
    expect(await selection()).toEqual([0,5]);
    expect(await scroll()).toBe(start);
    await page.setViewportSize({width:390,height:320});
    await expect(field).toBeInViewport({ratio:1});
    await page.getByRole('button',{name:'Scroll to top'}).click();
    await expect.poll(scroll).toBe(0);
    await expect(page.getByRole('tab',{selected:true})).toHaveText('Player 1');
});

test('primary results expire, clear without editing and stay dismissed after late replies',async({page})=>{
    await page.clock.install();
    const type='STASH_PERFORMER';
    const state={players:[{...player('1'),type}],histories:{[type]:{recentUrls:['7'],recentUrlNames:{7:'Seven'}}}};
    let finish,waiting=false;
    const pending=new Promise(resolve=>finish=resolve);
    await page.route('http://pippy.test/**',async route=>{
        const url=new URL(route.request().url());
        if(url.pathname==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
        if(url.searchParams.get('q')==='late'){waiting=true;await pending;}
        return route.fulfill({json:[{id:'7',name:'Seven'}]});
    });
    await page.goto('http://pippy.test/session');
    const input=page.getByLabel('Performer name',{exact:true}),list=page.locator('.suggestions').first();
    const clear=page.getByRole('button',{name:'Clear performer name'});
    await input.focus();
    await expect(clear).toBeHidden();
    await expect(list).toHaveText('Seven');
    await page.clock.fastForward(14000);
    await expect(list).toHaveText('Seven');
    await page.clock.fastForward(1000);
    await expect(list).toBeEmpty();
    await input.fill('Sev');
    await expect(list).toHaveText('Seven');
    const playback=page.getByText('Playback',{exact:true});
    await playback.click();
    await expect(page.getByLabel('Playback position')).toBeVisible();
    await expect(list).toBeEmpty();
    await expect(input).toHaveValue('Sev');
    await page.getByText('Playlist',{exact:true}).filter({visible:true}).click();
    await input.fill('late');
    await expect.poll(()=>waiting).toBe(true);
    await clear.focus();
    await clear.press('Enter');
    await expect(input).not.toBeFocused();
    await expect(input).toHaveValue('');
    await expect(clear).toBeHidden();
    const received=page.waitForResponse(r=>r.url().includes('q=late'));
    finish();
    await received;
    await page.clock.fastForward(1000);
    await expect(list).toBeEmpty();
});

test('individual Play uses the saved selection and updates the toolbar as buffering ends',async({page})=>{
    const saved={...player('1'),url:'http://media.test/saved.m3u',playing:false};
    const state={players:[saved,player('2')],recentUrls:[],recentUrlNames:{}};
    const commands=[];
    await page.route('http://pippy.test/**',route=>{
        const pathName=new URL(route.request().url()).pathname;
        if(pathName==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
        if(pathName==='/session/state')return route.fulfill({json:stateResponse(state)});
        commands.push(pathName);
        Object.assign(saved,{queueLength:2,playbackState:'Buffering'});
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    await page.getByText('Playback',{exact:true}).filter({visible:true}).click();
    await page.getByRole('group',{name:'Playback controls'}).getByRole('button',{name:'Play',exact:true}).click();
    await expect(page.getByRole('button',{name:'Stop playback'})).toBeEnabled();
    await expect(page.getByRole('button',{name:'Play all'})).toBeVisible();
    Object.assign(saved,{playing:true,playbackState:'Playing'});
    await expect(page.getByRole('button',{name:'Pause all'})).toBeVisible({timeout:1200});
    expect(commands).toEqual(['/session/players/1/play']);
});

test('global play follows actual playback across tabs, reloads and playback ending',async({page})=>{
    const state={players:[player('1'),player('2')],recentUrls:[],recentUrlNames:{},hiddenAll:false};
    await page.route('http://pippy.test/**',route=>{
        const url=new URL(route.request().url());
        if(url.pathname==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
        if(url.pathname.endsWith('/play-all'))state.players[1].playing=true;
        if(url.pathname.endsWith('/pause-all'))state.players[1].playing=false;
        if(url.pathname.endsWith('/toggle-hide-all'))state.hiddenAll=!state.hiddenAll;
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    const pause=page.locator('#pauseAll'),hide=page.getByRole('button',{name:'Hide all'});
    await expect(page.locator('.player-strip > *').evaluateAll(nodes=>nodes.map(n=>n.id))).resolves.toEqual(['pauseAll','stopAll','hideAll','playerTabs']);
    const tab=await page.getByRole('button',{name:'Stop all'}).boundingBox();
    for(const button of [pause,hide]){
        const bounds=await button.boundingBox();
        expect(Math.abs(bounds.y-tab.y)).toBeLessThan(1);
    }
    await expect(pause).toHaveAccessibleName('Play all');
    const playIcon=await pause.innerHTML();
    await pause.click();
    await expect(pause).toHaveAccessibleName('Pause all');
    expect(await pause.innerHTML()).not.toBe(playIcon);
    await hide.click();
    await page.getByRole('tab',{name:'Player 2'}).click();
    await page.reload();
    await expect(pause).toHaveAccessibleName('Pause all');
    await page.getByRole('tab',{name:'Player 1'}).click();
    await pause.press('Space');
    await expect(pause).toHaveAccessibleName('Play all');
    expect(await pause.innerHTML()).toBe(playIcon);
    await pause.click();
    await expect(pause).toHaveAccessibleName('Pause all');
    state.players[1].playing=false;
    await expect(pause).toHaveAccessibleName('Play all');
    await expect(hide).toHaveAttribute('aria-pressed','true');
    await hide.press('Enter');
    await expect(hide).toHaveAttribute('aria-pressed','false');
    await expect(page.getByRole('tab',{selected:true})).toHaveText('Player 1');
});

for(const width of [390,1100]){
    test('reload restores player, group and scroll at '+width+'px',async({page})=>{
        await page.setViewportSize({width,height:470});
        const second=player('2'),players=[player('1'),second];
        await page.route('http://pippy.test/**',route=>new URL(route.request().url()).pathname==='/session'
            ?route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')})
            :route.fulfill({json:stateResponse({players,recentUrls:[],recentUrlNames:{}})}));
        await page.goto('http://pippy.test/session');
        await page.getByRole('tab',{name:'Player 2'}).click();
        const group=page.getByRole('tabpanel').getByText('Sizing',{exact:true});
        await group.click();
        const top=await page.evaluate(()=>{scrollTo(0,230);return scrollY;});
        expect(top).toBeGreaterThan(0);
        players.reverse();
        second.size=65;
        await page.reload();
        await expect(page.locator('#player-2-size')).toBeVisible();
        await expect(page.locator('#player-2-size')).toHaveValue('65');
        await expect.poll(()=>page.evaluate(()=>scrollY)).toBe(top);
        await group.click();
        await page.reload();
        await expect(group).toBeVisible();
        await expect(page.getByRole('tabpanel').locator('details[open]')).toHaveCount(0);
    });
}

test('two outages reconnect once, keep local logs and never replay a command',async({page})=>{
    const second=player('2'),players=[player('1'),second];
    let offline=false,commands=0,checks=0,inFlight=0,peak=0;
    await page.route('http://pippy.test/**',async route=>{
        const request=route.request(),url=new URL(request.url());
        if(url.pathname==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
        if(request.method()==='POST')commands++;
        if(offline){
            if(url.pathname==='/session/state'){
                checks++;
                peak=Math.max(peak,++inFlight);
                await new Promise(resolve=>setTimeout(resolve,300));
                inFlight--;
            }
            return route.abort('failed');
        }
        if(url.pathname==='/session/diagnostics')return route.fulfill({body:''});
        return route.fulfill({json:stateResponse({players,recentUrls:[],recentUrlNames:{}})});
    });
    await page.goto('http://pippy.test/session');
    await page.getByRole('tab',{name:'Player 2'}).click();
    const panel=page.getByRole('tabpanel'),error=page.locator('#controllerError');
    for(const size of [43,62]){
        offline=true;
        const before=checks;
        await panel.getByRole('switch',{name:'Loop Playlist'}).click();
        await expect(error).toBeVisible();
        await expect(error).toHaveText('Can’t connect to PippyPlayer on the TV.');
        await expect.poll(()=>checks,{timeout:7500}).toBeGreaterThan(before+1);
        await expect(page.locator('#outage')).toBeVisible();
        await expect(panel).toBeHidden();
        await expect(page.locator('#snapshotTime')).toHaveText('No TV logs received');
        await expect(page.locator('#copySnapshot')).toBeDisabled();
        if(size===43){
            expect(await pasteLogs(page,'#copyOffline')).toContain('POST /players/2/loop-playlist');
            players.push(player('3'));
        }
        second.size=size;
        offline=false;
        if(size===43)await page.locator('#checkConnection').click();
        await expect(error).toBeHidden({timeout:6000});
        await expect(page.getByRole('tab',{name:'Player 3'})).toBeVisible();
        await expect(panel.locator('[data-control=size]')).toHaveValue(String(size));
        await expect(panel.getByRole('switch',{name:'Loop Playlist'})).toBeChecked();
    }
    expect(peak).toBe(1);
    expect(commands).toBe(2);
    await page.getByText('Debug',{exact:true}).click();
});

test('branding keeps every player accent and selected tab color on mobile and desktop',async({page})=>{
    const colors={DEFAULT:'#205c99',STASH_DLNA:'#6b4c3a',STASH_API:'#8c4a15',STASH_SCENES:'#12665c',STASH_PERFORMER:'#6a408e',STASH_PATH:'#40569c',STASH_TAG:'#923452'};
    const players=Object.keys(colors).map((type,i)=>({...player(String(i)),type}));
    const histories=Object.fromEntries(players.map(({type})=>[type,{recentUrls:[],recentUrlNames:{}}]));
    await page.route('http://pippy.test/session',route=>route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')}));
    await page.route('http://pippy.test/session/state',route=>route.fulfill({json:stateResponse({players,histories})}));
    await page.goto('http://pippy.test/session');
    for(const width of [390,1200])for(const colorScheme of ['light','dark']){
        await page.setViewportSize({width,height:844});
        await page.emulateMedia({colorScheme});
        await expect(page.locator('body')).toHaveCSS('--primary',colorScheme==='dark'?'#cfbaff':'#5829b5');
        for(const {id,type} of players){
            const tab=page.locator('#player-selector-'+id);
            await tab.click();
            const rgb='rgb('+colors[type].slice(1).match(/../g).map(n=>parseInt(n,16)).join(', ')+')';
            await expect(page.locator('body')).toHaveCSS('--accent',colors[type]);
            await expect(tab).toHaveCSS('background-color',rgb);
            await expect(page.locator('#player-panel-'+id+' .primary')).toHaveCSS('background-color',rgb);
            expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);
        }
    }
});

for(const width of [390,1100]){
    test('shared navigation anchors headings and nested rows at '+width+'px',async({page})=>{
        await page.setViewportSize({width,height:430});
        const players=['DEFAULT','STASH_DLNA','STASH_TAG'].map((type,i)=>({
            ...player(String(i+1)),type,edgeSoftnessAdvanced:i===0,fadeFalloffAdvanced:i===1,
            edgeSoftnessLeft:21+i,fadeFalloffLeft:71+i,volume:33+i
        }));
        const histories=Object.fromEntries(players.map(p=>[p.type,{recentUrls:[],recentUrlNames:{}}]));
        const writes=[];
        await page.route('http://pippy.test/**',route=>{
            const request=route.request(),url=new URL(request.url());
            if(request.method()==='POST')writes.push(request.postData());
            if(url.pathname==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
            if(url.pathname==='/session/state')return route.fulfill({json:stateResponse({players,histories})});
            return route.fulfill({body:''});
        });
        await page.goto('http://pippy.test/session');
        const panel=page.getByRole('tabpanel');
        const tab=id=>page.locator('#player-selector-'+id).click();
        const section=key=>panel.locator('[data-group="'+key+'"]');
        const heading=key=>section(key).locator(':scope > summary');
        const row=field=>panel.locator('[data-control="'+field+'"]');
        const y=locator=>locator.evaluate(el=>el.getBoundingClientRect().top);
        const pinned=await page.locator('.player-navigation').evaluate(el=>el.getBoundingClientRect().height);
        const align=async locator=>{
            await locator.evaluate((el,top)=>scrollBy(0,el.getBoundingClientRect().top-top),pinned+16);
            return y(locator);
        };
        for(const key of ['position','playback','sizing','playlist','display','playback','position']){
            await heading(key).evaluate(el=>el.scrollIntoView({block:'center'}));
            await heading(key).click();
            await expect(section(key)).toHaveAttribute('open','');
            expect(await y(heading(key))).toBeGreaterThanOrEqual(pinned);
            expect(await y(heading(key))).toBeLessThan(330);
        }
        const pos=await y(heading('position'));
        await tab(2);
        expect(await y(heading('position'))).toBeCloseTo(pos,0);
        await heading('position').click();
        await tab(3);
        await expect(panel.locator(':scope>details[open]')).toHaveCount(0);
        await heading('savedFilter').click();
        await tab(1);
        await expect(panel.locator(':scope>details[open]')).toHaveCount(0);
        await tab(3);
        await expect(section('savedFilter')).toHaveAttribute('open','');
        await heading('playback').click();
        const volume=await align(row('volume'));
        for(const id of [1,2,3]){
            await tab(id);
            expect(await y(row('volume'))).toBeCloseTo(volume,0);
            await expect(row('volume')).toHaveValue(String(32+id));
        }
        const jump=panel.locator('.jump');
        const second=await align(jump);
        await tab(1);
        expect(await y(jump)).toBeCloseTo(second,0);
        await heading('display').click();
        await heading('edgeSoftness').click();
        await tab(2);
        await expect(row('edgeSoftnessLeft')).toBeVisible();
        await expect(row('edgeSoftnessAdvanced')).not.toBeChecked();
        await expect(row('fadeFalloffLeft')).toBeHidden();
        await heading('edgeSoftness').click();
        await heading('fadeFalloff').click();
        await tab(1);
        await expect(row('edgeSoftnessLeft')).toBeHidden();
        await expect(row('edgeSoftnessAdvanced')).toBeChecked();
        await expect(row('fadeFalloffLeft')).toBeVisible();
        await expect(row('fadeFalloffAdvanced')).not.toBeChecked();
        await heading('edgeSoftness').click();
        const left=await align(row('fadeFalloffLeft'));
        await tab(2);
        expect(await y(row('fadeFalloffLeft'))).toBeCloseTo(left,0);
        await expect(row('edgeSoftnessLeft')).toHaveValue('22');
        await expect(row('fadeFalloffLeft')).toHaveValue('72');
        await page.reload();
        await expect(row('fadeFalloffLeft')).toBeVisible();
        await expect(row('edgeSoftnessLeft')).toBeVisible();
        expect(await y(row('fadeFalloffLeft'))).toBeCloseTo(left,0);
        await heading('edgeSoftness').click();
        const collapsed=await align(row('fadeFalloffLeft'));
        await tab(1);
        await page.waitForTimeout(1300);
        expect(await y(row('fadeFalloffLeft'))).toBeCloseTo(collapsed,0);
        await heading('fadeFalloff').click();
        await tab(3);
        await expect(section('display').locator('details[open]')).toHaveCount(0);
        const debug=page.locator('#developerTools>summary');
        await debug.click();
        await tab(1);
        await expect(page.locator('#developerTools')).toHaveAttribute('open','');
        expect(await y(debug)).toBeGreaterThanOrEqual(pinned);
        expect(await y(debug)).toBeLessThan(330);
        expect(writes).toEqual([]);
    });
}

function updateLink(players,source,field,action,data){
    const members=players.filter(p=>p.linkedFields.includes(field));
    if(action==='link'){
        if(data.get('enabled')==='true'){
            if(members.length)source[field]=members[0][field];
            source.linkedFields.push(field);
        }else source.linkedFields=source.linkedFields.filter(key=>key!==field);
        return;
    }
    const raw=data.get(action==='rating-overlay'?'enabled':field);
    source[field]=typeof source[field]==='boolean'?raw==='true':Number(raw);
    if(members.includes(source))for(const member of members)member[field]=source[field];
}

for(const width of [360,1100]){
    test('layout links and rapid offset steps at '+width+'px',async({page})=>{
        await page.setViewportSize({width,height:760});
        const players=[player('1'),player('2'),player('3')];
        players.forEach((p,i)=>Object.assign(p,{offsetX:10*i,offsetY:-1-i,size:30+5*i,zoom:1+i/10}));
        await page.route('http://pippy.test/**',async route=>{
            const req=route.request(),url=new URL(req.url());
            if(url.pathname==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
            if(url.pathname.endsWith('/state'))return route.fulfill({json:stateResponse({players,recentUrls:[],recentUrlNames:{}})});
            const [,id,action]=url.pathname.match(/players\/(\d+)\/(link|config)$/);
            const source=players.find(p=>p.id===id);
            const data=new URLSearchParams(req.postData());
            const field=action==='link'?data.get('field'):[...data.keys()][0];
            if(action==='config')await new Promise(resolve=>setTimeout(resolve,60));
            updateLink(players,source,field,action,data);
            return route.fulfill({body:'OK'});
        });
        await page.goto('http://pippy.test/session');
        const panel=page.getByRole('tabpanel');
        const tab=id=>page.getByRole('tab',{name:'Player '+id,exact:true}).click();
        const button=name=>panel.getByRole('button',{name,exact:true});
        const link=field=>panel.locator('[data-link="'+field+'"]');
        await panel.getByText('Position',{exact:true}).click();
        await expect(panel.locator('.offset-steps button')).toHaveText(['−5%','−1%','+1%','+5%','−5%','−1%','+1%','+5%']);
        expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBe(width);
        await expect(link('offsetY')).toHaveAccessibleName('Link vertical screen offset');
        await expect(link('offsetY')).toHaveAttribute('aria-pressed','false');
        await link('offsetY').click();
        await expect(link('offsetY')).toHaveAccessibleName('Unlink vertical screen offset');
        await tab(2);
        await expect(link('offsetY')).toHaveAttribute('aria-pressed','false');
        await expect(panel.locator('[data-control="offsetY"]')).toHaveValue('-2');
        await link('offsetY').click();
        await expect.poll(()=>players.map(p=>p.offsetY)).toEqual([-1,-1,-3]);
        await expect(link('offsetY')).toHaveAttribute('aria-pressed','true');
        const y=panel.locator('[data-control="offsetY"]');
        await expect(y).toHaveValue('-1');
        await button('Vertical screen offset +1%').click();
        await panel.locator('.offset-steps').last().evaluate(row=>{
            for(const i of [3,3,1,2,0])row.children[i].click();
        });
        await expect.poll(()=>players.map(p=>p.offsetY)).toEqual([5,5,-3]);
        expect(players.map(p=>p.offsetX)).toEqual([0,10,20]);
        await y.fill('99');
        await button('Vertical screen offset +5%').click();
        await expect.poll(()=>players[0].offsetY).toBe(100);
        await y.fill('-99');
        await button('Vertical screen offset −5%').click();
        await expect.poll(()=>players[0].offsetY).toBe(-100);
        await page.reload();
        await expect(link('offsetY')).toHaveAttribute('aria-pressed','true');
        await button('Reset vertical screen offset').click();
        await expect.poll(()=>players.map(p=>p.offsetY)).toEqual([0,0,-3]);
        await link('offsetY').click();
        await button('Vertical screen offset −1%').click();
        await expect.poll(()=>players.map(p=>p.offsetY)).toEqual([0,-1,-3]);
        await panel.getByText('Sizing',{exact:true}).click();
        await link('size').click();
        await tab(3);
        await expect(panel.locator('[data-control="size"]')).toHaveValue('40');
        await link('size').click();
        await expect(panel.locator('[data-control="size"]')).toHaveValue('35');
        await button('Reset size').click();
        await expect.poll(()=>players.map(p=>p.size)).toEqual([30,30,30]);
        expect(players.map(p=>p.zoom)).toEqual([1,1.1,1.2]);
        for(const id of [1,2,3,2,1,3]){
            await tab(id);
            await expect(link('size')).toHaveAttribute('aria-pressed',String(id!==1));
            await expect(link('zoom')).toHaveAttribute('aria-pressed','false');
            await expect(panel.locator('[data-control="zoom"]')).toHaveValue(String(players[id-1].zoom));
        }
        await link('zoom').click();
        await expect.poll(()=>players[2].linkedFields).toContain('zoom');
        expect(players.map(p=>p.zoom)).toEqual([1,1.1,1.2]);
    });
}

for(const width of [360,1100]){
    test('visual links and 45-degree rotation steps at '+width+'px',async({page})=>{
        await page.setViewportSize({width,height:760});
        const players=['STASH_API','STASH_DLNA','DEFAULT'].map((type,i)=>({
            ...player(String(i+1)),type,rotation:30+i,flipVertical:i===1,
            edgeSoftnessTop:20+i,fadeFalloffTop:60+i,edgeSoftnessAdvanced:i===1,
            showRatingOverlay:i!==0,skipStars:i+1
        }));
        const histories=Object.fromEntries(players.map(({type})=>[type,{recentUrls:[],recentUrlNames:{}}]));
        await page.route('http://pippy.test/**',route=>{
            const req=route.request(),url=new URL(req.url());
            if(url.pathname==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
            if(url.pathname.endsWith('/state'))return route.fulfill({json:stateResponse({players,histories})});
            const [,id,action]=url.pathname.match(/players\/(\d+)\/(link|config|rating-overlay)$/);
            const source=players.find(p=>p.id===id);
            const fields=new URLSearchParams(req.postData());
            const field=action==='link'?fields.get('field'):action==='rating-overlay'?'showRatingOverlay':[...fields.keys()][0];
            updateLink(players,source,field,action,fields);
            return route.fulfill({body:'OK'});
        });
        await page.goto('http://pippy.test/session');
        const panel=page.getByRole('tabpanel'),link=k=>panel.locator('[data-link="'+k+'"]');
        const tab=id=>page.getByRole('tab',{name:'Player '+id,exact:true}).click();
        const row=k=>panel.locator('[data-control="'+k+'"]');
        const values=k=>players.map(p=>p[k]);
        const group=name=>panel.getByText(name,{exact:true}).click();
        await group('Flip and Rotate');
        expect((await link('flipHorizontal').boundingBox()).width).toBe(48);
        const steps=panel.locator('.rotation-steps button');
        await expect(steps).toHaveText(['−45°','+45°']);
        expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBe(width);
        for(const [i,angle] of [[1,75],[1,120],[0,75],[0,30],[0,-15]]){
            await steps.nth(i).click();
            await expect.poll(()=>values('rotation')).toEqual([angle,31,32]);
            await expect(row('rotationValue')).toHaveText(angle+'°');
        }
        for(const [start,i,angle] of [[350,1,360],[-350,0,-360]]){
            await row('rotation').fill(String(start));
            await steps.nth(i).click();
            await expect.poll(()=>values('rotation')).toEqual([angle,31,32]);
        }
        await panel.getByRole('button',{name:'Reset rotation'}).click();
        await expect.poll(()=>values('rotation')).toEqual([0,31,32]);
        await link('rotation').click();
        await link('flipHorizontal').click();
        await tab(2);
        await link('rotation').click();
        await link('flipHorizontal').click();
        await expect(row('rotation')).toHaveValue('0');
        await row('flipHorizontal').click();
        await steps.nth(0).click();
        await steps.nth(0).click();
        await expect.poll(()=>values('rotation')).toEqual([-90,-90,32]);
        await expect.poll(()=>values('flipHorizontal')).toEqual([true,true,false]);
        expect(values('flipVertical')).toEqual([false,true,false]);
        await panel.getByRole('button',{name:'Reset rotation'}).click();
        await expect.poll(()=>values('rotation')).toEqual([0,0,32]);
        await group('Display');
        await panel.locator('[data-group=edgeSoftness]>summary').click();
        await expect(link('edgeSoftnessTop')).toHaveAccessibleName('Link top edge softness');
        await link('edgeSoftnessTop').click();
        await tab(3);
        await link('edgeSoftnessTop').click();
        await expect.poll(()=>values('edgeSoftnessTop')).toEqual([20,21,21]);
        await tab(2);
        expect(values('fadeFalloffTop')).toEqual([60,61,62]);
        expect(values('edgeSoftnessAdvanced')).toEqual([false,true,false]);
        await group('Overlays');
        expect((await link('showRatingOverlay').boundingBox()).width).toBe(48);
        await link('showRatingOverlay').click();
        await tab(1);
        await expect(row('showRatingOverlay')).not.toBeChecked();
        await link('showRatingOverlay').click();
        await expect(row('showRatingOverlay')).toBeChecked();
        await row('showRatingOverlay').click();
        await expect.poll(()=>values('showRatingOverlay')).toEqual([false,false,true]);
        await link('showRatingOverlay').click();
        await row('showRatingOverlay').click();
        await expect.poll(()=>values('showRatingOverlay')).toEqual([true,false,true]);
        expect(values('skipStars')).toEqual([1,2,3]);
        await tab(3);
        await expect(link('showRatingOverlay')).toHaveCount(0);
        await expect(link('edgeSoftnessTop')).toHaveAttribute('aria-pressed','true');
    });
}

test('Crossfade belongs to each Playlist and preserves loop and opacity across reloads',async({page})=>{
    const players=[{...player('1'),crossfade:false,opacity:50,loopPlaylist:false},{...player('2'),crossfade:false}];
    const writes=[];
    await page.route('http://pippy.test/**',route=>{
        const req=route.request(),url=new URL(req.url());
        if(url.pathname==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
        if(url.pathname.endsWith('/state'))return route.fulfill({json:stateResponse({players,recentUrls:[],recentUrlNames:{}})});
        writes.push(url.pathname);
        players[0].crossfade=new URLSearchParams(req.postData()).get('enabled')==='true';
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    const panel=page.getByRole('tabpanel');
    const toggle=panel.getByRole('switch',{name:'Crossfade'});
    await expect(panel.locator('label:has([data-control=loopPlaylist])+label')).toHaveText('Crossfade');
    await expect(toggle).not.toBeChecked();
    await toggle.click();
    await expect.poll(()=>players[0].crossfade).toBe(true);
    await page.getByRole('tab',{name:'Player 2'}).click();
    await expect(toggle).not.toBeChecked();
    await page.getByRole('tab',{name:'Player 1'}).click();
    await page.reload();
    await expect(toggle).toBeChecked();
    await expect(panel.getByRole('switch',{name:'Loop Playlist'})).not.toBeChecked();
    await expect(panel.locator('[data-control=opacity]')).toHaveValue('50');
    expect(writes).toEqual(['/session/players/1/crossfade']);
});

test('Face speed preserves manual selection and independent player preferences',async({page})=>{
    const players=[{...player('1'),speed:1.25,effectiveSpeed:1.25},player('2')];
    await page.route('http://pippy.test/**',route=>{
        const req=route.request(),url=new URL(req.url());
        if(url.pathname==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
        if(url.pathname.endsWith('/state'))return route.fulfill({json:stateResponse({players,recentUrls:[],recentUrlNames:{}})});
        if(url.pathname==='/session/players/1/speed'){
            players[0].speed=Number(new URLSearchParams(req.postData()).get('speed'));
            return route.fulfill({body:'OK'});
        }
        if(url.pathname==='/session/players/1/second-speed'){
            const form=new URLSearchParams(req.postData());
            players[0].secondSpeedEnabled=form.get('enabled')==='true';
            players[0].secondDelay=Number(form.get('delay'));
            players[0].secondSpeed=Number(form.get('speed'));
            return route.fulfill({body:'OK'});
        }
        expect(url.pathname).toBe('/session/players/1/face-speed');
        const form=new URLSearchParams(req.postData()),p=players[0];
        p.faceSpeedEnabled=form.get('enabled')==='true';
        p.absentDelay=Number(form.get('delay'));
        p.absentSpeed=Number(form.get('speed'));
        p.effectiveSpeed=p.faceSpeedEnabled?p.absentSpeed:p.speed;
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    const panel=page.getByRole('tabpanel'),open=()=>panel.getByText('Playback',{exact:true}).click();
    await open();
    const toggle=panel.getByRole('switch',{name:'Change speed when no face is visible'});
    const delay=panel.getByLabel('Delay before speed change (seconds)'),rate=panel.getByLabel('Speed without faces');
    await expect(panel.getByText('Current speed')).toHaveCount(0);
    await expect(toggle).not.toBeChecked();
    await expect(delay).toHaveValue('1');
    await expect(rate).toHaveValue('2');
    await toggle.click();
    await expect.poll(()=>players[0].faceSpeedEnabled).toBe(true);
    const speed=panel.getByRole('combobox',{name:'Default playback speed',exact:true});
    await expect(speed).toHaveValue('1.25');
    expect(players[0].speed).toBe(1.25);
    await expect(rate.locator('option')).toHaveText(['0.5×','1×','1.25×','1.5×','2×','2.5×','3×','4×','6×']);
    for(const value of ['2.5','3','4','6']){
        await rate.selectOption(value);
        await expect.poll(()=>players[0].absentSpeed).toBe(Number(value));
    }
    await rate.selectOption('1.5');
    await expect.poll(()=>players[0].absentSpeed).toBe(1.5);
    await delay.fill('3');
    await delay.blur();
    await expect.poll(()=>players[0].absentDelay).toBe(3);
    const second=panel.getByRole('switch',{name:'Second speed change'});
    const extra=panel.getByLabel('Additional delay (seconds)'),nextRate=panel.getByLabel('Second speed',{exact:true});
    await expect(second).not.toBeChecked();
    await expect(extra).toHaveValue('5');
    await expect(nextRate).toHaveValue('3');
    await second.click();
    await expect.poll(()=>players[0].secondSpeedEnabled).toBe(true);
    await nextRate.selectOption('6');
    await expect.poll(()=>players[0].secondSpeed).toBe(6);
    await extra.fill('8');
    await extra.blur();
    await expect.poll(()=>players[0].secondDelay).toBe(8);
    for(const [input,key,target] of [[delay,'absentDelay',0.5],[extra,'secondDelay',1.5]]){
        await input.fill('1');
        await input.blur();
        const buttons=input.locator('..').getByRole('button');
        await expect(buttons).toHaveText(['−','+']);
        await buttons.first().click();
        await expect(input).toHaveValue('0.5');
        await buttons.first().click();
        await buttons.first().click();
        await expect(input).toHaveValue('0');
        await buttons.last().click();
        await expect(input).toHaveValue('0.5');
        await buttons.last().click();
        await expect(input).toHaveValue('1');
        await expect(input).not.toBeFocused();
        await input.fill(String(target));
        await input.blur();
        await expect.poll(()=>players[0][key]).toBe(target);
    }
    players[0].effectiveSpeed=6;
    await expect(speed).toHaveValue('1.25');
    await page.reload();
    await expect(speed).toHaveValue('1.25');
    await expect(delay).toHaveValue('0.5');
    await expect(second).toBeChecked();
    await expect(extra).toHaveValue('1.5');
    await expect(nextRate).toHaveValue('6');
    await expect(rate).toHaveValue('1.5');
    await speed.selectOption('1.5');
    await expect.poll(()=>players[0].speed).toBe(1.5);
    expect(players[0].effectiveSpeed).toBe(6);
    await toggle.click();
    await expect.poll(()=>players[0].effectiveSpeed).toBe(1.5);
    await expect(speed).toHaveValue('1.5');
    await rate.selectOption('1.25');
    await expect.poll(()=>players[0].absentSpeed).toBe(1.25);
    await page.getByRole('tab',{name:'Player 2',exact:true}).click();
    await expect(speed).toHaveValue('1');
    await expect(delay).toHaveValue('1');
    await expect(rate).toHaveValue('2');
});

test('Automatic speed edits do not submit or invalidate the playlist',async({page})=>{
    const current={...player('1'),url:'http://media.test/sample.mp4',queueLength:1};
    const sources=[];
    await page.route('http://pippy.test/**',route=>{
        const pathname=new URL(route.request().url()).pathname;
        if(pathname==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
        if(pathname==='/session/state')return route.fulfill({json:stateResponse({players:[current],recentUrls:[],recentUrlNames:{}})});
        if(pathname.endsWith('/source'))sources.push(pathname);
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    const panel=page.getByRole('tabpanel');

    const delays=panel.getByRole('spinbutton');
    await expect(delays).toHaveCount(2);
    for(const delay of await delays.all()){
        await delay.press('Enter');
        await delay.fill('');
        expect(await panel.evaluate(form=>form.checkValidity())).toBe(true);
        await delay.fill('1');
    }
    expect(sources).toEqual([]);
    await panel.getByText('Playlist',{exact:true}).click();
    await panel.getByLabel('Video URL').press('Enter');
    await expect.poll(()=>sources).toEqual(['/session/players/1/source']);
});

test('Overlays keep independent controls on supported players',async({page})=>{
    const players=[{...player('1'),type:'STASH_API',opacity:50},player('2')];
    const histories={DEFAULT:{recentUrls:[],recentUrlNames:{}},STASH_API:{recentUrls:[],recentUrlNames:{}}};
    await page.route('http://pippy.test/**',route=>{
        const req=route.request(),url=new URL(req.url());
        if(url.pathname==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
        if(url.pathname.endsWith('/state'))return route.fulfill({json:stateResponse({players,histories})});
        expect(url.pathname).toBe('/session/players/1/overlays');
        for(const [key,value] of new URLSearchParams(req.postData()))
            players[0][key]=key==='showSpeedOverlay'?value==='true':Number(value);
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    const panel=page.getByRole('tabpanel');
    await panel.getByText('Overlays',{exact:true}).click();
    const group=panel.locator('[data-group=overlays]');
    const rating=group.getByRole('slider',{name:'Rating overlay opacity'});
    const speed=group.getByRole('slider',{name:'Playback speed overlay opacity'});
    await expect(group.getByRole('switch',{name:'Show playback speed overlay'})).toBeChecked();
    await expect(rating).toHaveValue('100');
    await expect(speed).toHaveValue('100');
    await rating.press('Home');
    await expect.poll(()=>players[0].ratingOverlayOpacity).toBe(0);
    await speed.press('ArrowLeft');
    await expect.poll(()=>players[0].speedOverlayOpacity).toBe(99);
    const toggle=group.getByRole('switch',{name:'Show playback speed overlay'});
    await toggle.click();
    await expect.poll(()=>players[0].showSpeedOverlay).toBe(false);
    for(const [name,field,initial] of [['Rating','ratingOverlayPosition',9],['Playback speed','speedOverlayPosition',3]]){
        const grid=group.getByRole('group',{name:name+' overlay position'});
        await expect(grid.locator('[aria-pressed=true]')).toHaveText(String(initial));
        for(let n=1;n<=9;n++){
            await grid.getByRole('button',{name:String(n),exact:true}).click();
            await expect.poll(()=>players[0][field]).toBe(n);
            await expect(grid.locator('[aria-pressed=true]')).toHaveText(String(n));
        }
    }
    expect(players[0].opacity).toBe(50);
    expect(players[0].showRatingOverlay).toBe(true);
    await page.reload();
    await expect(toggle).not.toBeChecked();
    await expect(speed).toHaveValue('99');
    await group.getByRole('button',{name:'Reset playback speed overlay opacity'}).click();
    await expect.poll(()=>players[0].speedOverlayOpacity).toBe(100);
    await page.getByRole('tab',{name:'Player 2'}).click();
    await expect(group.getByRole('switch')).toHaveCount(1);
    await expect(toggle).toBeChecked();
    await expect(rating).toHaveCount(0);
    await expect(group.locator('.overlay-grid [aria-pressed=true]')).toHaveText('3');
});

test('person bounds are optional and independent of face settings and other players',async({page})=>{
    const players=[player('1'),player('2')];
    await page.route('http://pippy.test/**',route=>{
        const r=route.request(),p=new URL(r.url()).pathname;
        if(p==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
        if(p==='/session/state')return route.fulfill({json:stateResponse({players,recentUrls:[],recentUrlNames:{}})});
        expect(p).toBe('/session/players/1/config');
        const [[field,value]]=new URLSearchParams(r.postData());
        players[0][field]=field==='centeringEasing'?value:JSON.parse(value);
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    const group=page.locator('#player-panel-1 [data-group=person]');
    await group.getByText('Person Detection').click();
    const auto=group.getByRole('switch',{name:'Auto-center'});
    const seconds=group.getByLabel('Centering animation duration (seconds)');
    const easing=group.getByLabel('Easing');
    await expect(easing).toHaveValue('SMOOTH');
    for(const mode of ['LINEAR','EASE_IN','EASE_OUT']){
        await easing.selectOption(mode);
        await expect.poll(()=>players[0].centeringEasing).toBe(mode);
    }
    await expect(auto).not.toBeChecked();
    await expect(seconds).toHaveValue('1');
    await group.getByRole('button',{name:'Increase centering duration'}).click();
    await expect.poll(()=>players[0].centeringSeconds).toBe(1.1);
    await auto.click();
    await expect.poll(()=>players[0].autoCenter).toBe(true);
    const toggle=group.getByRole('switch',{name:'Show person bounds'});
    await expect(toggle).not.toBeChecked();
    await toggle.click();
    await expect.poll(()=>players[0].showPersonBounds).toBe(true);
    await page.reload();
    await expect(page.locator('#player-panel-1 [data-control=showPersonBounds]')).toBeChecked();
    await expect(page.locator('#player-panel-2 [data-control=showPersonBounds]')).not.toBeChecked();
    if(!await toggle.isVisible())await group.locator('summary').click();
    await toggle.click();
    await expect.poll(()=>players[0].showPersonBounds).toBe(false);
    await expect(auto).toBeChecked();
    await expect(seconds).toHaveValue('1.1');
    expect(players[1].autoCenter).toBe(false);
    expect(players[1].centeringSeconds).toBe(1);
    await expect(easing).toHaveValue('EASE_OUT');
    await page.getByRole('tab',{name:'Player 2'}).click();
    await expect(page.locator('#player-panel-2 [data-control=centeringEasing]')).toHaveValue('SMOOTH');
});

test('Audio Detection saves independent thresholds and volume per player',async({page})=>{
    const state={players:[player('1'),player('2')],recentUrls:[],recentUrlNames:{}};
    await page.route('http://pippy.test/**',route=>{
        const req=route.request(),url=new URL(req.url());
        if(url.pathname==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
        if(url.pathname==='/session/state')return route.fulfill({json:stateResponse(state)});
        expect(url.pathname).toBe('/session/players/1/config');
        for(const [key,value] of new URLSearchParams(req.postData()))state.players[0][key]=JSON.parse(value);
        return route.fulfill({body:'OK'});
    });
    await page.goto('http://pippy.test/session');
    const first=page.locator('#player-panel-1 [data-group=audio]');
    await first.locator('summary').click();
    await expect(first.getByRole('switch')).toHaveCount(2);
    await expect(first.getByRole('slider')).toHaveCount(4);
    await first.getByRole('switch',{name:'Detect music'}).click();
    await first.getByRole('switch',{name:'Detect talking'}).click();
    const edits={musicConfidence:36,musicVolume:7,talkingConfidence:71,talkingVolume:82};
    for(const [key,value] of Object.entries(edits))await page.locator('#player-1-'+key).fill(String(value));
    await expect.poll(()=>state.players[0]).toMatchObject({...edits,detectMusic:true,detectTalking:true,volume:50});
    await first.getByRole('button',{name:'Reset music volume'}).click();
    await expect.poll(()=>state.players[0].musicVolume).toBe(0);
    await page.getByRole('tab',{name:'Player 2'}).click();
    await expect(page.locator('#player-2-detectMusic')).not.toBeChecked();
    await expect(page.locator('#player-2-talkingVolume')).toHaveValue('50');
});

test.describe('Mobile control groups',()=>{
    test.use({hasTouch:true,viewport:{width:320,height:640}});
    test('global actions fit a zoomed phone and replay only saved selections after Stop all',async({page})=>{
        await page.setViewportSize({width:287,height:600});
        const state={players:[{...player('1'),url:'one',playing:true,queueLength:1,playbackState:'Playing'},
            {...player('2'),url:'two',queueLength:1,playbackState:'Paused'},player('3')],recentUrls:[],recentUrlNames:{}};
        const requests=[];
        await page.route('http://pippy.test/**',route=>{
            const pathName=new URL(route.request().url()).pathname;
            if(pathName==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
            if(pathName==='/session/state')return route.fulfill({json:stateResponse(state)});
            requests.push(pathName);
            if(pathName==='/session/stop-all'){
                for(const p of state.players)Object.assign(p,{queueLength:0,playing:false,playbackState:'Stopped'});
            }
            if(pathName==='/session/play-all'){
                for(const p of state.players.filter(p=>p.url))Object.assign(p,{queueLength:1,playing:true,playbackState:'Playing'});
            }
            if(pathName==='/session/pause-all')for(const p of state.players)p.playing=false;
            return route.fulfill({body:'OK'});
        });
        await page.goto('http://pippy.test/session');
        const stop=page.getByRole('button',{name:'Stop all'});
        const toolbar=page.locator('.player-navigation > button,.player-strip > button');
        await expect(toolbar).toHaveCount(6);
        const top=(await stop.boundingBox()).y;
        for(const button of await toolbar.all()){
            await expect(button).toBeInViewport({ratio:1});
            expect((await button.boundingBox()).y).toBeCloseTo(top);
        }
        await stop.tap();
        await expect(page.locator('[data-action=stop]:disabled')).toHaveCount(3);
        await expect(page.locator('[data-action=play]:enabled')).toHaveCount(2);
        await page.getByRole('button',{name:'Play all'}).tap();
        await expect(page.locator('[data-action=stop]:enabled')).toHaveCount(2);
        await page.getByRole('button',{name:'Pause all'}).tap();
        await expect(page.getByRole('button',{name:'Play all'})).toBeVisible();
        await expect(page.getByRole('tab')).toHaveCount(3);
        expect(requests).toEqual(['/session/stop-all','/session/play-all','/session/pause-all']);
    });

    test('visibility, drafts and reset work across player types and reloads',async({page})=>{
        const players=[{...player('1'),volume:23},{...player('2'),type:'STASH_TAG'}];
        const histories={DEFAULT:{recentUrls:[],recentUrlNames:{}},STASH_TAG:{recentUrls:[],recentUrlNames:{}}};
        const writes=[];
        await page.route(/^http:\/\/pippy\.test(:\d+)?\//,route=>{
            const req=route.request(),url=new URL(req.url());
            if(req.method()==='POST')writes.push(url.pathname);
            if(url.pathname==='/session')return route.fulfill({path:path.join(__dirname,'../app/src/main/assets/controller.html')});
            if(url.pathname==='/session/state')return route.fulfill({json:stateResponse({players,histories})});
            return route.fulfill({json:[]});
        });
        await page.goto('http://pippy.test/session');
        const menu=page.getByRole('button',{name:'Control groups'});
        const dialog=page.getByRole('dialog');
        const order=dialog.getByRole('switch',{name:'Reorder control groups'});
        const action=name=>dialog.getByRole('button',{name,exact:true}).tap();
        const rows=dialog.locator('#groupRows > *');
        const active=page.getByRole('tabpanel');
        const groups=active.locator(':scope > details:visible');
        const open=active.locator(':scope > details[open]');
        await expect(menu).toBeInViewport({ratio:1});
        await active.getByText('Position',{exact:true}).tap();
        await menu.tap();
        await expect(dialog).toBeInViewport({ratio:1});
        await dialog.getByRole('checkbox',{name:'Playback'}).tap();
        await order.tap();
        await expect(rows.first()).toHaveText('Playback');
        await expect(rows.last()).toHaveText('Debug');
        await expect(rows.last().getByRole('button')).toHaveCount(0);
        await expect(dialog.getByRole('button',{name:'Move Saved scene filter down'})).toBeDisabled();
        await action('Move Playlist up');
        await expect(rows.first()).toHaveText('Playlist');
        await order.tap();
        await expect(rows.first()).toHaveText('Playback');
        await order.tap();
        await action('Move Playlist up');
        await action('Cancel');
        await expect(open).toHaveAttribute('data-group','position');
        await menu.tap();
        await expect(rows.first()).toHaveText('Playback');
        await order.tap();
        await action('Move Playlist up');
        await action('Move Recent up');
        await action('Move Recent up');
        await action('Save');
        await expect(open).toHaveAttribute('data-group','position');
        await expect(groups.first()).toHaveAttribute('data-group','recent');
        await page.getByRole('tab',{name:'Player 2'}).tap();
        await page.reload();
        await expect(groups.first()).toHaveAttribute('data-group','recent');
        await expect(groups.last()).toHaveAttribute('data-group','savedFilter');
        await page.goto('http://pippy.test:8123/session');
        await expect(groups.first()).toHaveAttribute('data-group','recent');
        await page.getByRole('tab',{name:'Player 2'}).tap();
        await expect(groups.last()).toHaveAttribute('data-group','savedFilter');
        await expect(active.locator('[data-group=playback]')).toBeHidden();
        await menu.tap();
        const boxes=dialog.locator('#groupRows input');
        await expect(boxes).toHaveCount(14);
        for(const input of await boxes.all()){
            if(await input.isChecked())await input.tap();
            await expect(input).not.toBeChecked();
        }
        await action('Close');
        await expect(groups).toHaveCount(0);
        await expect(page.locator('#developerTools')).toBeHidden();
        await menu.tap();
        await action('Reset to defaults');
        await expect(dialog.getByRole('checkbox',{checked:false})).toHaveCount(0);
        await action('Close');
        await page.goto('http://pippy.test/session');
        await expect(groups.first()).toHaveAttribute('data-group','playback');
        await expect(page.locator('#developerTools')).toBeVisible();
        await page.getByRole('tab',{name:'Player 1'}).tap();
        await expect(groups).toHaveCount(12);
        await expect(page.locator('#player-1-volume')).toHaveValue('23');
        expect(writes).toEqual([]);
    });
});
