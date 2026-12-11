package com.hjl.oj.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.IService;
import com.hjl.oj.model.dto.note.NoteAddRequest;
import com.hjl.oj.model.dto.note.NoteQueryRequest;
import com.hjl.oj.model.dto.note.NoteUpdateRequest;
import com.hjl.oj.model.entity.Note;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.NoteOverviewVO;
import com.hjl.oj.model.vo.NoteSummaryVO;
import com.hjl.oj.model.vo.NoteVO;

import java.util.List;

/**
 * 笔记：作者能看能改；分享给了好友的，那个好友能只读地看（还是好友才行）。其他人当作不存在
 */
public interface NoteService extends IService<Note> {

    int MAX_TITLE_LENGTH = 80;

    int MAX_CONTENT_LENGTH = 100_000;

    NoteVO addNote(NoteAddRequest request, User loginUser);

    /**
     * 保存标题和正文；版本号对不上（在别处改过了）抛 CONFLICT_ERROR
     */
    NoteVO updateNote(NoteUpdateRequest request, User loginUser);

    boolean deleteNote(long noteId, User loginUser);

    /**
     * 自己的笔记可以改；好友分享给我的只读（readOnly = true，带作者）
     */
    NoteVO getNote(long noteId, User loginUser);

    /**
     * 这个人能不能看这篇笔记：作者本人，或者作者分享给了他、而且两人还是好友。
     * 笔记里的图也按它判断（ImageService.canView）
     */
    boolean isVisibleTo(Note note, User user);

    /**
     * 只取 id 和作者（判断能不能看笔记里的图用），不读正文（最多 10 万字）；不存在为 null
     */
    Note getForVisibility(long noteId);

    /**
     * 我的笔记，按最近修改排；keyword 在标题和正文里找
     */
    Page<NoteSummaryVO> listMyNotes(NoteQueryRequest request, User loginUser);

    /**
     * 好友分享给我的笔记（作者还是好友的），新分享的在前
     */
    List<NoteSummaryVO> listSharedWithMe(User loginUser);

    /**
     * 我的笔记总览：一共几篇、挂题的和自由的各几篇、笔记最多的几个标签
     */
    NoteOverviewVO getMyOverview(User loginUser);
}
