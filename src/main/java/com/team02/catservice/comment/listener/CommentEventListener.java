package com.team02.catservice.comment.listener;

import com.team02.catservice.comment.service.CommentService;
import com.team02.catservice.post.event.PostDeleteEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class CommentEventListener {

    private final CommentService commentService;

    @EventListener
    public void handlePostDeleted(PostDeleteEvent event){
        this.commentService.deleteAllByPost(event.postId());
    }

}
