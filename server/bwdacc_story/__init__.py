"""ComfyUI adapter. Uses the existing paired /prompt and /history transport only."""
import os
import json
import shutil
from pathlib import Path
from .core import Runtime, encode

RUNTIME = Runtime()


def catalog():
    folder = os.environ.get("BWDACC_WRITING_DIR")
    executable = os.environ.get("BWDACC_LLAMA_SERVER")
    if folder and executable and Path(executable).is_file():
        return sorted(str(p) for p in Path(folder).glob("*.gguf") if p.is_file()), executable
    import nodes
    base = nodes.NODE_CLASS_MAPPINGS.get('LlamaServerVisionCaption')
    if not base:
        return [], ''
    required = base.INPUT_TYPES()['required']
    files = [p for p in required['model_path'][0] if str(p).lower().endswith('.gguf')
             and not any(x in Path(p).name.lower() for x in ('mmproj', 'dflash', 'drafter'))]
    return files, required['llama_server_path'][1]['default']


class BwdaccStoryWriter:
    @classmethod
    def INPUT_TYPES(cls):
        files, _ = catalog()
        return {'required': {'model': (files or ['unavailable'],),
            'payload': ('STRING', {'multiline': True}), 'request_id': ('STRING', {'default': ''}),
            'context': ([8192, 16384, 4096],), 'max_tokens': ('INT', {'default':1536,'min':64,'max':3072}),
            'temperature': ('FLOAT', {'default':.7,'min':0.,'max':1.2})}}
    RETURN_TYPES = ('STRING',)
    FUNCTION = 'execute'
    CATEGORY = 'bwdacc/writing'
    OUTPUT_NODE = True

    @classmethod
    def IS_CHANGED(cls, **kwargs):
        return float('nan')

    def execute(self, model, payload, request_id, context, max_tokens, temperature):
        files, executable = catalog()
        if model not in files or len(payload.encode()) > 2_000_000:
            raise ValueError('Invalid writing model or payload')
        document = json.loads(payload)
        if not isinstance(document, dict):
            raise ValueError('Invalid writing request')
        path = Path(model)
        if os.name == 'nt' and 'Bonsai' in path.name:
            executable = path.parent.parent / 'runtime-2.5' / 'llama-server.exe'
        elif not Path(executable).is_file():
            executable = shutil.which(str(executable)) or executable
        if not Path(executable).is_file():
            raise ValueError('Writing runtime is unavailable')
        import comfy.model_management
        import nodes
        legacy_unload = nodes.NODE_CLASS_MAPPINGS.get('LlamaServerUnload')
        if legacy_unload:
            legacy_unload().unload('', 'all_servers', False)
        comfy.model_management.unload_all_models()
        comfy.model_management.soft_empty_cache()
        result = RUNTIME.generate(document, path, executable, int(context), int(max_tokens), float(temperature))
        value = encode(result)
        return {'ui': {'text': [value]}, 'result': (value,)}


def on_prompt(data):
    graph = data.get('prompt', {})
    if not any(n.get('class_type') == 'BwdaccStoryWriter' for n in graph.values() if isinstance(n, dict)):
        RUNTIME.release_for_media()
    return data


NODE_CLASS_MAPPINGS = {'BwdaccStoryWriter': BwdaccStoryWriter}
NODE_DISPLAY_NAME_MAPPINGS = {'BwdaccStoryWriter': 'bwdacc · Writing'}
try:
    from server import PromptServer
    PromptServer.instance.add_on_prompt_handler(on_prompt)
    # Arrival callbacks alone miss media that was already queued before a writer starts.
    # The synchronous executor boundary runs before that job allocates any model memory.
    import execution
    original_execute = execution.PromptExecutor.execute
    if not getattr(original_execute, '_bwdacc_writing', False):
        def guarded_execute(self, prompt, *args, **kwargs):
            if not any(n.get('class_type') == 'BwdaccStoryWriter' for n in prompt.values() if isinstance(n, dict)):
                RUNTIME.close()
            return original_execute(self, prompt, *args, **kwargs)
        guarded_execute._bwdacc_writing = True
        execution.PromptExecutor.execute = guarded_execute
except (ImportError, AttributeError):
    pass
