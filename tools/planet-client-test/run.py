#!/usr/bin/env python3
"""Run independent NeoForge JVMs on loopback from the exported dev classpath. No player worlds/accounts."""
import argparse,contextlib,json,os,pathlib,shutil,socket,subprocess,sys,tempfile,time,uuid
def main():
    ap=argparse.ArgumentParser();ap.add_argument('--case',choices=['smoke','camera','motion','blocks','snowball','minecart'],default='smoke')
    ap.add_argument('--garden-sign', action='store_true', help='Put a vanilla double-sided text sign on the second side-facing grass pedestal.')
    ap.add_argument('--check-camera', action='store_true', help='After a successful motion run (and optional snowball), run the genuine F5/picking case on the same connected actor.')
    ap.add_argument('--check-snowball', action='store_true', help='After a successful motion run, use normal input to throw a single snowball and require the peer to receive and draw it.')
    ap.add_argument('--world',choices=['planetary','ordinary'],default='planetary');ap.add_argument('--clients',type=int,choices=[1,2],default=2)
    ap.add_argument('--test-world-template', type=pathlib.Path, help='Optional closed disposable test world without players; copied, never opened in place.')
    ap.add_argument('--limit',type=int,default=480);ap.add_argument('--output',type=pathlib.Path);ap.add_argument('--keep-game',action='store_true')
    args=ap.parse_args()
    if args.garden_sign and args.case!='blocks':ap.error('--garden-sign is a blocks fixture only')
    if args.case=='blocks' and args.world!='planetary':ap.error('blocks requires the disposable planetary world')
    if args.case in ['motion','snowball','minecart'] and args.clients!=2:ap.error(args.case+' requires two independently connected clients')
    if (args.check_snowball or args.check_camera) and args.case!='motion':ap.error('post-gait checks require a two-client motion run')
    sub=pathlib.Path(__file__).resolve().parents[2]; launch=json.loads((sub/'build/planet-client-test/launch.json').read_text())
    out=(args.output or pathlib.Path(tempfile.mkdtemp(prefix='nadir-clients-'))).resolve();out.mkdir(parents=True,exist_ok=True)
    if any(out.iterdir()): raise ValueError('Output must be an empty test directory')
    print('NADIR_QA_DIR='+str(out),flush=True)
    pg={}; logs={}; players=['actor','observer'][:args.clients]; deadline=time.monotonic()+args.limit
    with socket.socket() as sock: sock.bind(('127.0.0.1',0));port=sock.getsockname()[1]
    # Only localhost, no account credentials. Offline mode is restricted to this disposable test world.
    base={**os.environ,'NADIR_QA_DIR':str(out),'NADIR_QA_CASE':args.case,'NADIR_QA_WORLD':args.world,'NADIR_QA_THROW_TEST':'1' if args.check_snowball or args.case=='snowball' else '0','NADIR_QA_F5_EXTRA':'1' if args.check_camera else '0','NADIR_QA_SIGN':'1' if args.garden_sign else '0',
          'ALSOFT_DRIVERS':'null','LIBGL_ALWAYS_SOFTWARE':os.environ.get('LIBGL_ALWAYS_SOFTWARE','1'),
          'LP_NUM_THREADS':os.environ.get('LP_NUM_THREADS','2')}
    for k in ['JAVA_TOOL_OPTIONS','_JAVA_OPTIONS','JDK_JAVA_OPTIONS']:base.pop(k,None)
    def start(role):
        client=role!='server'; spec=launch['client' if client else 'server'];cwd=out/('game-'+role);cwd.mkdir()
        (cwd/'natives').mkdir();(cwd/'config').mkdir();(cwd/'config/fml.toml').write_text('versionCheck=false\nmaxThreads=2\nearlyWindowControl=false\ndisableOptimizedDFU=false\n')
        if not client:
            if args.test_world_template:
                template=args.test_world_template.resolve()
                if args.world!='planetary' or not (template/'level.dat').is_file() or any((template/'playerdata').glob('*.dat')):
                    raise ValueError('Only a closed, explicitly selected disposable planetary test world without player data is accepted')
                shutil.copytree(template,cwd/'world',ignore=shutil.ignore_patterns('session.lock'))
            (cwd/'eula.txt').write_text('eula=true\n')
            preset='sable_orbits:planetary' if args.world=='planetary' else 'minecraft:flat'
            (cwd/'server.properties').write_text('server-ip=127.0.0.1\nserver-port='+str(port)+'\nonline-mode=false\nenforce-secure-profile=false\n'
                 'level-type='+preset+'\nlevel-seed=12619\nspawn-protection=0\ndifficulty=peaceful\nview-distance=3\nsimulation-distance=3\n'
                 'max-players=2\nmax-tick-time=420000\nsync-chunk-writes=false\nallow-flight=true\n')
        else:
            (cwd/'options.txt').write_text('version:3955\nfullscreen:false\nautoJump:false\nrenderDistance:3\nsimulationDistance:5\n'
                    'pauseOnLostFocus:false\nmaxFps:30\nenableVsync:false\nparticles:2\ncloudStatus:false\ngraphicsMode:0\nmipmapLevels:0\nuseVbo:true\n'
                    'onboardAccessibility:false\nlang:en_us\nfov:0.0\nbobView:true\nshowAutosaveIndicator:false\nsoundCategory_master:0.0\njoinedFirstServer:true\n')
        cmd=list(spec['argv']); # Apply caps after ModDev's VM @-file, before its dev launcher.
        entry=cmd.index('net.neoforged.devlaunch.Main')
        cmd[entry:entry]=['-Xmx1152M' if client else '-Xmx1408M','-Xms120M','-XX:+UseSerialGC','-XX:ActiveProcessorCount=2','-XX:-UsePerfData',
                          '-Djava.net.preferIPv4Stack=true','-Dio.netty.transport.noNative=true','-Dorg.lwjgl.system.SharedLibraryExtractPath='+str(cwd/'natives')]
        if client:
            name='NadirActor' if role=='actor' else 'NadirObserver'
            cmd+=['--username',name,'--uuid',str(uuid.uuid5(uuid.NAMESPACE_DNS,name)).replace('-',''),'--accessToken','0',
                  '--width','640','--height','384','--quickPlayMultiplayer','127.0.0.1:'+str(port)]
        logs[role]=(out/(role+'.log')).open('wb')
        pg[role]=subprocess.Popen(cmd,cwd=cwd,env={**base,**spec['env'],'NADIR_QA_ROLE':role},stdout=logs[role],stderr=subprocess.STDOUT,stdin=subprocess.PIPE)
    def wait_for(condition,description):
        while not condition():
            if time.monotonic()>deadline: raise RuntimeError('Timeout: '+description)
            for role,p in pg.items():
                if p.poll() is not None:raise RuntimeError(f'{role} exited {p.returncode} before {description}; see {role}.log')
            time.sleep(.5)
    try:
        start('server'); wait_for(lambda:'Done (' in (out/'server.log').read_text(errors='replace'),'server ready')
        for role in players:
            start(role);wait_for(lambda r=role:(out/('ready-'+r+'.txt')).exists(),role+' joined and ticked')
            print((out/('ready-'+role+'.txt')).read_text(),flush=True)
        if args.case not in ['smoke','snowball']:
            wait_for(lambda:(out/'qa-result.txt').exists(),'case result'); result=(out/'qa-result.txt').read_text().strip()
            if not result.startswith('PASS'):raise RuntimeError(result)
            print(result,flush=True)
        extras=[]
        if args.case=='snowball': extras+=['snowball-actor-scene.txt','snowball-observer-scene.txt']
        if args.case=='snowball' and args.world=='planetary': extras+=['snowball-window.txt']
        if args.check_snowball or args.case=='snowball':extras+=['snowball-launch.txt','snowball-peer.txt']
        if args.check_camera:extras+=['camera-extra.txt']
        errors=[]
        for file in extras:
            wait_for(lambda: (out/file).exists(), file)
            result=(out/file).read_text().strip();print(result,flush=True)
            if not result.startswith('PASS'):
                if file.endswith('-scene.txt') or file=='snowball-window.txt':raise RuntimeError(result)
                errors.append(result)
        if errors:raise RuntimeError('; '.join(errors))
        print('NADIR_CLIENTS_PASS',args.case,args.world,len(players),flush=True)
    finally:
        for role in reversed(list(pg)):
            p=pg[role]
            if p.poll() is None:
                if role=='server':
                    with contextlib.suppress(OSError):p.stdin.write(b'stop\n');p.stdin.flush()
                    with contextlib.suppress(subprocess.TimeoutExpired):p.wait(15)
                if p.poll() is None:p.terminate()
                try:p.wait(6)
                except subprocess.TimeoutExpired:p.kill();p.wait()
            logs[role].close()
        if not args.keep_game:
            for role in pg:shutil.rmtree(out/('game-'+role),ignore_errors=True)
if __name__=='__main__':main()
