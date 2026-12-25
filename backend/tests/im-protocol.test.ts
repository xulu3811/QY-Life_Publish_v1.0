import test from 'node:test';
import assert from 'node:assert/strict';
import { buildSessionPreview, normalizeChatMessageType } from '../src/services/chatService.js';

test('Chat message type normalizer maps uppercase/lowercase & aliases without degrading to text', () => {
  assert.equal(normalizeChatMessageType('IMAGE'), 'image');
  assert.equal(normalizeChatMessageType('image'), 'image');
  assert.equal(normalizeChatMessageType('IMG'), 'image');
  assert.equal(normalizeChatMessageType('POST_CARD'), 'post_card');
  assert.equal(normalizeChatMessageType('product_card'), 'post_card');
  assert.equal(normalizeChatMessageType('PRODUCT'), 'post_card');
  assert.equal(normalizeChatMessageType('VOICE'), 'audio');
  assert.equal(normalizeChatMessageType('audio'), 'audio');
  assert.equal(normalizeChatMessageType('LOCATION'), 'location');
  assert.equal(normalizeChatMessageType('TEXT'), 'text');
  assert.equal(normalizeChatMessageType(undefined), 'text');
});

test('Chat session preview formats image, voice, location, and post_card JSON cleanly', () => {
  assert.equal(buildSessionPreview('image', 'https://43.163.203.127/uploads/a.webp'), '[图片]');
  assert.equal(buildSessionPreview('audio', 'https://43.163.203.127/uploads/a.m4a|5'), '[语音消息]');
  assert.equal(buildSessionPreview('location', '{"lat":24.5,"lng":112.1}'), '[位置]');
  assert.equal(
    buildSessionPreview(
      'post_card',
      JSON.stringify({ id: 'p1', title: '连山壮族瑶族 本地老师傅 水电管道', price: 0, image: '/assets/a.webp' }),
    ),
    '[信息卡片] 连山壮族瑶族 本地老师傅 水电管道',
  );
  assert.equal(buildSessionPreview('post_card', 'invalid-json'), '[信息卡片]');
  assert.equal(buildSessionPreview('text', '你好，请问还有吗？'), '你好，请问还有吗？');
});
