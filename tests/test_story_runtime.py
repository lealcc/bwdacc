import importlib.util
from pathlib import Path
import json
import unittest
from unittest.mock import patch

spec=importlib.util.spec_from_file_location('story_core',Path(__file__).parents[1]/'server/bwdacc_story/core.py')
core=importlib.util.module_from_spec(spec);spec.loader.exec_module(core)

class PackingTests(unittest.TestCase):
    def count(self,messages):return sum(len(m['content']) for m in messages)//3+20
    def test_small_context_preserves_canon_and_reserve(self):
        p={'request':'continue','bible':'Lia does not know Rui is her brother.','scenes':[{'id':str(i),'text':'old prose '*1000,'summary':'Lia found a key.'} for i in range(100)]}
        messages,stats=core.pack_context(p,self.count,4096,1024)
        self.assertLessEqual(stats['input_tokens']+1024+192,4096)
        self.assertIn(p['bible'],messages[-1]['content'])
        self.assertGreater(stats['summarized_scenes'],0)
        self.assertEqual(json.loads(messages[-1]['content'])['accepted_scenes'][-1]['id'],'99')
    def test_oversized_instructions_not_silently_removed(self):
        with self.assertRaisesRegex(core.ContextFull,'instructions_too_long'):core.pack_context({'bible':'X'*50000},self.count,4096,1024)
    def test_imported_huge_scene_keeps_ending(self):
        messages,stats=core.pack_context({'scenes':[{'text':'A '*60000+'ENDING'}]},self.count,4096,1024)
        self.assertIn('ENDING',messages[-1]['content']);self.assertEqual(stats['summarized_scenes'],1)
    def test_memory_reads_source_not_old_summary(self):
        messages,_=core.pack_context({'task':'memory','source':'New source','bible':'Not supplied','scenes':[]},self.count,4096,512)
        self.assertIn('New source',messages[-1]['content']);self.assertNotIn('Not supplied',messages[-1]['content'])
    def test_chosen_order_is_chronological(self):
        messages,_=core.pack_context({'scenes':[{'id':str(i),'text':str(i)} for i in range(4)]},self.count,4096,512)
        self.assertEqual([x['id'] for x in json.loads(messages[-1]['content'])['accepted_scenes']],['0','1','2','3'])
    def test_invalid_scene_list(self):
        with self.assertRaises(ValueError):core.pack_context({'scenes':{}},self.count,4096,512)
    def test_invalid_older_scene(self):
        with self.assertRaisesRegex(ValueError,'invalid_scene'):core.pack_context({'scenes':[None]+[{'text':'a'}]*30},self.count,4096,512)
    def test_excerpt_is_verbatim_and_marked(self):
        value='First. '+('middle '*1000)+' Final.';short=core.excerpt(value)
        self.assertTrue(short.startswith('First.'));self.assertTrue(short.endswith('Final.'));self.assertIn('[…]',short)

class FakeResponse:
    def __init__(self,events,fail=False):self.events=events;self.fail=fail
    def __enter__(self):return self
    def __exit__(self,*a):pass
    def __iter__(self):
        for value in self.events:yield b'data: '+json.dumps(value).encode()+b'\n'
        if self.fail:raise TimeoutError()

class RuntimeTests(unittest.TestCase):
    def test_cancelled_idle_callback_cannot_evict_new_request(self):
        r=core.Runtime();self.addCleanup(r.close);r.idle_generation=8
        with patch.object(r,'close') as close:
            r.expire(7);close.assert_not_called()
            r.expire(8);close.assert_called_once()
    def runtime(self):
        r=core.Runtime();r.ensure=lambda *a:True;r.call=lambda *a,**k:{'default_generation_settings':{'n_ctx':4096}};r.token_count=lambda m:100
        self.addCleanup(r.close);return r
    def test_partial_preserved_on_timeout(self):
        r=self.runtime();response=FakeResponse([{'choices':[{'delta':{'content':'Saved scene'}}]}],True)
        with patch.object(core.urllib.request,'urlopen',return_value=response):result=r.generate({},'model','exe',4096,512)
        self.assertEqual(result['text'],'Saved scene');self.assertTrue(result['partial']);self.assertEqual(result['finish_reason'],'timeout')
    def test_length_is_not_successful_completion(self):
        response=FakeResponse([{'choices':[{'delta':{'content':'Part'},'finish_reason':'length'}]}])
        with patch.object(core.urllib.request,'urlopen',return_value=response):result=self.runtime().generate({},'model','exe',4096,512)
        self.assertEqual(result['text'],'Part');self.assertEqual(result['finish_reason'],'length');self.assertTrue(result['partial'])
    def test_effective_server_limit_used(self):
        r=self.runtime();response=FakeResponse([{'choices':[{'delta':{'content':'End'},'finish_reason':'stop'}]}])
        with patch.object(core.urllib.request,'urlopen',return_value=response):result=r.generate({},'model','exe',16384,512)
        self.assertEqual(result['context_limit'],4096);self.assertFalse(result['partial'])
    def test_foreign_port_never_killed(self):
        r=core.Runtime(port=18195);self.addCleanup(r.close)
        with patch.object(core.socket.socket,'connect_ex',return_value=0),patch.object(core.subprocess,'Popen') as proc:
            with self.assertRaisesRegex(RuntimeError,'writing_port_busy'):r.ensure('model','exe',4096)
            proc.assert_not_called()

if __name__=='__main__':unittest.main()
