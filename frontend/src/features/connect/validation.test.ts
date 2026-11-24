import { describe, expect, it } from 'vitest'
import { appNameError, parseRepository, portError, suggestAppName } from './validation'

describe('저장소 주소', () => {
  it('SSH, HTTPS, owner/name 을 받는다', () => {
    expect(parseRepository('git@github.com:o/app.git')).toEqual({ owner: 'o', name: 'app' })
    expect(parseRepository('https://github.com/o/app')).toEqual({ owner: 'o', name: 'app' })
    expect(parseRepository('o/my.app')).toEqual({ owner: 'o', name: 'my.app' })
  })
  it('GitHub 가 아니거나 경로 조작이면 거부한다', () => {
    expect(parseRepository('https://gitlab.com/o/app')).toBeNull()
    expect(parseRepository('o/..')).toBeNull()
    expect(parseRepository('o')).toBeNull()
    expect(parseRepository('o/app/extra')).toBeNull()
  })
})

describe('앱 이름', () => {
  it('RFC 1123 과 길이 경계', () => {
    expect(appNameError('web', 'team-a')).toBeUndefined()
    expect(appNameError('a'.repeat(40), 't')).toBeUndefined()
    expect(appNameError('a'.repeat(41), 't')).toMatch('40자')
    expect(appNameError('Web', 't')).toBeDefined()
    expect(appNameError('-web', 't')).toBeDefined()
    expect(appNameError('', 't')).toBeDefined()
  })
  it('네임스페이스 63자를 넘으면 거부한다', () => {
    expect(appNameError('a'.repeat(40), 'b'.repeat(18))).toBeUndefined()
    expect(appNameError('a'.repeat(40), 'b'.repeat(19))).toMatch('63자')
  })
  it('저장소 이름에서 후보를 만든다', () => {
    expect(suggestAppName('My_Service.API')).toBe('my-service-api')
  })
})

describe('포트', () => {
  it('1024~65535', () => {
    expect(portError('8080')).toBeUndefined()
    expect(portError('1024')).toBeUndefined()
    expect(portError('1023')).toBeDefined()
    expect(portError('65536')).toBeDefined()
    expect(portError('80a')).toBeDefined()
  })
})
