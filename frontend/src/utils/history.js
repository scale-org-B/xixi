// 历史记录管理工具

const HISTORY_KEYS = {
  CANVAS: 'canvas_history',
  CHAT: 'chat_history'
}

const MAX_HISTORY = 10

export const historyManager = {
  // ========== 画布历史 ==========
  
  /**
   * 保存画布项目到历史记录
   * @param {Object} project - 画布项目数据
   * @returns {boolean} - 是否保存成功
   */
  saveCanvas(project) {
    try {
      const history = this.getCanvasHistory()
      const newProject = {
        ...project,
        savedAt: new Date().toISOString(),
        id: project.id || Date.now()
      }
      
      // 检查是否已存在（通过id或name）
      const existingIndex = history.findIndex(
        h => h.id === newProject.id || h.name === newProject.name
      )
      
      if (existingIndex >= 0) {
        // 更新现有项目
        history[existingIndex] = newProject
      } else {
        // 添加新项目到开头
        history.unshift(newProject)
        
        // 如果超过限制，删除最后一个
        if (history.length > MAX_HISTORY) {
          const removed = history.pop()
          console.log(`[History] 已删除最旧的项目: ${removed.name}`)
          return { success: true, removed: removed }
        }
      }
      
      localStorage.setItem(HISTORY_KEYS.CANVAS, JSON.stringify(history))
      return { success: true }
    } catch (error) {
      console.error('[History] 保存画布失败:', error)
      return { success: false, error: error.message }
    }
  },
  
  /**
   * 获取画布历史记录
   * @returns {Array} - 历史记录数组
   */
  getCanvasHistory() {
    try {
      const data = localStorage.getItem(HISTORY_KEYS.CANVAS)
      return data ? JSON.parse(data) : []
    } catch (error) {
      console.error('[History] 获取画布历史失败:', error)
      return []
    }
  },
  
  /**
   * 删除指定的画布历史记录
   * @param {string|number} id - 项目ID
   * @returns {boolean} - 是否删除成功
   */
  deleteCanvas(id) {
    try {
      const history = this.getCanvasHistory()
      const filtered = history.filter(h => h.id !== id)
      localStorage.setItem(HISTORY_KEYS.CANVAS, JSON.stringify(filtered))
      return true
    } catch (error) {
      console.error('[History] 删除画布历史失败:', error)
      return false
    }
  },
  
  /**
   * 清空所有画布历史
   */
  clearCanvasHistory() {
    localStorage.removeItem(HISTORY_KEYS.CANVAS)
  },
  
  /**
   * 获取画布历史数量
   * @returns {number}
   */
  getCanvasHistoryCount() {
    return this.getCanvasHistory().length
  },
  
  // ========== 对话历史 ==========
  
  /**
   * 保存对话历史
   * @param {Object} chat - 对话数据
   */
  saveChat(chat) {
    try {
      const history = this.getChatHistory()
      const newChat = {
        ...chat,
        savedAt: new Date().toISOString(),
        id: chat.id || Date.now()
      }
      
      // 检查是否已存在
      const existingIndex = history.findIndex(h => h.id === newChat.id)
      
      if (existingIndex >= 0) {
        history[existingIndex] = newChat
      } else {
        history.unshift(newChat)
        
        if (history.length > MAX_HISTORY) {
          history.pop()
        }
      }
      
      localStorage.setItem(HISTORY_KEYS.CHAT, JSON.stringify(history))
    } catch (error) {
      console.error('[History] 保存对话失败:', error)
    }
  },
  
  /**
   * 获取对话历史
   * @returns {Array}
   */
  getChatHistory() {
    try {
      const data = localStorage.getItem(HISTORY_KEYS.CHAT)
      return data ? JSON.parse(data) : []
    } catch (error) {
      console.error('[History] 获取对话历史失败:', error)
      return []
    }
  },
  
  /**
   * 删除指定对话
   * @param {string|number} id - 对话ID
   * @returns {boolean}
   */
  deleteChat(id) {
    try {
      const history = this.getChatHistory()
      const filtered = history.filter(h => h.id !== id)
      localStorage.setItem(HISTORY_KEYS.CHAT, JSON.stringify(filtered))
      return true
    } catch (error) {
      console.error('[History] 删除对话历史失败:', error)
      return false
    }
  },
  
  /**
   * 清空对话历史
   */
  clearChatHistory() {
    localStorage.removeItem(HISTORY_KEYS.CHAT)
  }
}

export default historyManager