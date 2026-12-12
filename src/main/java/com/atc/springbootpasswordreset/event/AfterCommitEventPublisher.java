package com.atc.springbootpasswordreset.event;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;


@Component
public class AfterCommitEventPublisher {

	private final ApplicationEventPublisher eventPublisher;

	public AfterCommitEventPublisher(ApplicationEventPublisher eventPublisher) {
		this.eventPublisher = eventPublisher;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void publish(Object event) {
		eventPublisher.publishEvent(event);
	}
}
