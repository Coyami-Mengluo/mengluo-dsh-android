import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { createRequire } from 'node:module';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';

// Loaded only by the opt-in SDK test as a peer of the shipped phone plugin.
export const name = 'android-phone-test';
export const inject = ['tools', 'skills', 'agentLoop'];
export function apply(ctx) {
  const start = async message => {
    if (message?.phoneProbe !== 'start') return;
    process.off('message', start);
    try {
      const require = createRequire(join(process.env.MENG_LUO_HARNESS_WEB_SDK, 'package.json'));
      const { createUserMessage } = await import(pathToFileURL(require.resolve('@deepseek-ai/dsh-llm')).href);
      const agent = await ctx.agentLoop.create(randomUUID(), {}, { cwd: process.cwd() });
      // Append an identified human message directly. Waking the model loop would require a provider.
      function human(text) {
        const user = createUserMessage({ source: { kind: 'user' }, content: [{ type: 'text', text }] });
        agent.session.append([['user/message', user, { surfaceOp: 'append' }]]);
      }
      async function invoke(name, args, status) {
        const batch = await ctx.tools.execute({
          calls: [{ type: 'tool-call', id: randomUUID(), name, arguments: args }], agent, signal: AbortSignal.timeout(4_000),
        });
        const result = batch.results[0].result;
        assert.equal(result.isError, false, name);
        assert.equal(result.value.status, status, name);
        assert.equal(result.value.lease, undefined);
        return result.value;
      }
      human('Run only in the isolated fixture');
      assert.equal(ctx.tools.getAll(agent).filter(tool => tool.name.startsWith('phone_')).length, 9);
      assert.equal((await ctx.skills.get('android-phone')).provider, 'mengluo-android-phone');
      await invoke('phone_begin', { purpose: 'Read fixture' }, 'active');
      const answer = await invoke('phone_ask', { question: 'Which?', options: ['A', 'B'], multiple: true }, 'answered');
      assert.deepEqual(answer.selected, ['A', 'B']); assert.equal(answer.text, 'Other');
      await invoke('phone_observe', {}, 'user_cancelled');
      await invoke('phone_begin', { purpose: 'Must not restart' }, 'user_cancelled');
      assert.ok(agent.session.snapshotEvents().some(event => event.type === 'agent/inbox/spliced'
        && JSON.stringify(event.data).includes('plugin:mengluo-android-phone')), 'Missing Stop notice');
      human('New isolated task');
      await invoke('phone_begin', { purpose: 'New human turn' }, 'active');
      process.send({ phoneProbe: 'passed' });
    } catch (error) {
      process.send({ phoneProbe: 'failed', error: error.message });
    }
  };
  process.on('message', start);
  ctx.effect(() => () => process.off('message', start));
}
